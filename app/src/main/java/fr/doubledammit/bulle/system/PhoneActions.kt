package fr.doubledammit.bulle.system

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import fr.doubledammit.bulle.command.ContactMatcher
import fr.doubledammit.bulle.command.PhoneAction
import fr.doubledammit.bulle.command.Spoken
import fr.doubledammit.bulle.core.Notebook
import fr.doubledammit.bulle.ui.MainActivity
import fr.doubledammit.bulle.ui.SettingsActivity
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Exécute les actions du téléphone comprises par [fr.doubledammit.bulle.command.ActionParser] :
 * applis système (réveil, téléphone, SMS, cartes, agenda, appareil photo), lampe, volume, réglages,
 * notes. Tout ce qui envoie ou appelle passe par l'appli concernée, pré-remplie : l'utilisateur
 * garde le dernier geste (rien n'est envoyé ni composé dans son dos).
 */
class PhoneActions(context: Context) {
    /** Ce que Bulle dit (vide = rien, par exemple sur de la musique), et la raison d'un échec. */
    data class Outcome(val say: String, val ok: Boolean = true, val problem: String? = null)

    private val app = context.applicationContext
    private val notebook = Notebook(app)

    private fun fail(say: String, problem: String) = Outcome(say, ok = false, problem = problem)

    private fun start(intent: Intent): Boolean = try {
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    fun perform(a: PhoneAction, now: LocalDateTime = LocalDateTime.now()): Outcome = when (a) {
        is PhoneAction.Alarm -> alarm(a, now)
        is PhoneAction.Timer -> timer(a)
        PhoneAction.ShowAlarms ->
            if (start(Intent(AlarmClock.ACTION_SHOW_ALARMS))) Outcome("Voici tes alarmes.") else noClock()
        PhoneAction.DismissAlarm ->
            if (start(Intent(AlarmClock.ACTION_DISMISS_ALARM))) Outcome("Choisis l'alarme à désactiver.") else noClock()
        PhoneAction.DismissTimer -> when {
            Build.VERSION.SDK_INT >= 28 && start(Intent(AlarmClock.ACTION_DISMISS_TIMER)) -> Outcome("Minuteur arrêté.")
            start(Intent(AlarmClock.ACTION_SHOW_TIMERS)) -> Outcome("Je t'ouvre les minuteurs.")
            else -> noClock()
        }
        is PhoneAction.Call -> call(a)
        is PhoneAction.Message -> message(a)
        is PhoneAction.Navigate -> navigate(a.place)
        is PhoneAction.PlayMusic -> music(a)
        is PhoneAction.Media -> media(a.key)
        is PhoneAction.YouTube ->
            if (start(youtube(a.query))) Outcome("Je cherche ${a.query} sur YouTube.") else fail("Je n'arrive pas à ouvrir YouTube.", "YouTube introuvable")
        is PhoneAction.WebSearch -> webSearch(a.query)
        is PhoneAction.Torch -> torch(a.on)
        is PhoneAction.Volume -> volume(a)
        is PhoneAction.Ringer -> ringer(a.vibrate)
        is PhoneAction.OpenSettings -> settings(a.panel)
        PhoneAction.TellTime -> Outcome("Il est ${Spoken.clock(now.hour, now.minute)}.")
        PhoneAction.TellDate -> Outcome("Nous sommes ${Spoken.date(now.toLocalDate())}.")
        PhoneAction.TellBattery -> battery()
        is PhoneAction.Note -> {
            notebook.addNote(a.text)
            Outcome("C'est noté.")
        }
        PhoneAction.ReadNotes -> readNotes()
        PhoneAction.ClearNotes -> {
            notebook.clearNotes()
            Outcome("Notes effacées.")
        }
        is PhoneAction.ListAdd -> listAdd(a.items)
        PhoneAction.ListRead -> notebook.list().let {
            if (it.isEmpty()) Outcome("Ta liste de courses est vide.") else Outcome("Sur ta liste : ${Spoken.list(it)}.")
        }
        is PhoneAction.ListRemove -> notebook.removeFromList(a.item).let {
            if (it != null) Outcome("J'ai enlevé $it de la liste.") else fail("Je ne trouve pas ${a.item} sur la liste.", "article absent de la liste")
        }
        PhoneAction.ListClear -> {
            notebook.clearList()
            Outcome("Liste de courses vidée.")
        }
        is PhoneAction.CalendarEvent -> calendar(a, now)
        PhoneAction.ShowAgenda -> {
            val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                .appendPath(now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().toString()).build()
            if (start(Intent(Intent.ACTION_VIEW, uri))) Outcome("Voici ton agenda.") else fail("Aucune appli d'agenda ne répond.", "pas d'appli d'agenda")
        }
        is PhoneAction.Camera -> {
            val intent = Intent(if (a.video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            if (start(intent)) Outcome(if (a.video) "Action !" else "Souris !") else fail("Je n'arrive pas à ouvrir l'appareil photo.", "appareil photo introuvable")
        }
        // Gérées par la session (réseau, question de relance) : jamais exécutées ici.
        is PhoneAction.Weather -> Outcome("")
        is PhoneAction.NeedMore -> Outcome(a.question)
    }

    private fun noClock() = fail("Aucune appli de réveil ne répond.", "pas d'appli de réveil")

    // ------------------------------------------------------------ Réveil et minuteur

    private fun alarm(a: PhoneAction.Alarm, now: LocalDateTime): Outcome {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, a.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, a.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, a.label ?: "Bulle")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (a.days.isNotEmpty()) intent.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(a.days))
        if (!start(intent)) return noClock()
        val at = Spoken.clock(a.hour, a.minute)
        val repeat = Spoken.repeat(a.days).let { if (it.isEmpty()) "" else ", $it" }
        // Le réveil d'Android vise la prochaine fois où il est cette heure-là : « demain » n'est pas transmissible.
        val warn = if (a.tomorrow && a.days.isEmpty() && LocalTime.of(a.hour, a.minute).isAfter(now.toLocalTime())) {
            " Attention, il sonnera aujourd'hui à cette heure-là : le réveil ne sait pas viser demain."
        } else {
            ""
        }
        return Outcome(if (a.label != null) "C'est noté : ${a.label}, à $at$repeat.$warn" else "Réveil réglé à $at$repeat.$warn")
    }

    private fun timer(a: PhoneAction.Timer): Outcome {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, a.seconds.coerceIn(1, 86_400))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        a.label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        if (!start(intent)) return noClock()
        val d = Spoken.duration(a.seconds)
        return Outcome(if (a.label != null) "C'est noté : ${a.label}, dans $d." else "Minuteur de $d lancé.")
    }

    // ------------------------------------------------------------ Appels et messages

    private sealed interface Who {
        data class Found(val name: String?, val number: String) : Who
        data class Problem(val outcome: Outcome) : Who
    }

    private fun resolve(contact: String?, number: String?): Who {
        if (number != null) return Who.Found(null, number)
        val name = contact ?: return Who.Problem(fail("Qui dois-je contacter ?", "destinataire manquant"))
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            start(Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_REQUEST_CONTACTS))
            return Who.Problem(
                fail(
                    "Pour te mettre en contact avec $name, autorise l'accès à tes contacts : je t'ouvre la demande. Redemande-moi ensuite.",
                    "accès aux contacts pas encore autorisé",
                ),
            )
        }
        val match = ContactMatcher.best(name, contacts())
            ?: return Who.Problem(fail("Je ne trouve pas $name dans tes contacts.", "contact introuvable : $name"))
        return Who.Found(match.name, match.number)
    }

    /** Numéros de téléphone des contacts, mobiles d'abord. */
    private fun contacts(): List<ContactMatcher.Contact> {
        val out = ArrayList<Pair<ContactMatcher.Contact, Boolean>>()
        runCatching {
            app.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                ),
                null, null, null,
            )?.use { c ->
                val name = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val number = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val type = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                while (c.moveToNext()) {
                    val n = c.getString(name) ?: continue
                    val num = c.getString(number) ?: continue
                    val mobile = type >= 0 && c.getInt(type) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    out += ContactMatcher.Contact(n, num) to mobile
                }
            }
        }
        return out.sortedByDescending { it.second }.map { it.first }.distinctBy { it.name.lowercase() }
    }

    private fun call(a: PhoneAction.Call): Outcome {
        val who = resolve(a.contact, a.number)
        if (who is Who.Problem) return who.outcome
        val found = who as Who.Found
        val label = found.name ?: found.number
        if (a.whatsapp) {
            return if (start(whatsapp(found.number, null))) {
                Outcome("J'ouvre WhatsApp avec $label : touche l'icône d'appel.")
            } else {
                fail("WhatsApp ne répond pas.", "WhatsApp introuvable")
            }
        }
        return if (start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(found.number))))) {
            Outcome("J'appelle $label : appuie sur le bouton d'appel.")
        } else {
            fail("Je n'arrive pas à ouvrir le téléphone.", "appli Téléphone introuvable")
        }
    }

    private fun message(a: PhoneAction.Message): Outcome {
        val who = resolve(a.contact, a.number)
        if (who is Who.Problem) return who.outcome
        val found = who as Who.Found
        val label = found.name ?: found.number
        val opened = if (a.whatsapp) {
            start(whatsapp(found.number, a.body))
        } else {
            start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(found.number))).putExtra("sms_body", a.body))
        }
        return if (opened) Outcome("Message pour $label prêt : vérifie-le et envoie.") else fail("Je n'arrive pas à ouvrir les messages.", "appli SMS introuvable")
    }

    private fun whatsapp(number: String, text: String?): Intent {
        val url = "https://api.whatsapp.com/send?phone=${Spoken.international(number)}" + (text?.let { "&text=" + Uri.encode(it) } ?: "")
        return Intent(Intent.ACTION_VIEW, Uri.parse(url))
    }

    // ------------------------------------------------------------ Itinéraire, musique, recherches

    private fun navigate(place: String): Outcome {
        val q = Uri.encode(place)
        val ok = start(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q"))) ||
            start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))) ||
            start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$q")))
        return if (ok) Outcome("C'est parti pour $place.") else fail("Aucune appli de cartes ne répond.", "pas d'appli de cartes")
    }

    private fun music(a: PhoneAction.PlayMusic): Outcome {
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, a.query)
        if (a.query.isBlank()) intent.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        when (a.app) {
            "spotify" -> intent.setPackage("com.spotify.music")
            "deezer" -> intent.setPackage("deezer.android.app")
            "youtube music" -> intent.setPackage("com.google.android.apps.youtube.music")
        }
        return when {
            start(intent) -> Outcome(if (a.query.isBlank()) "Musique !" else "Je lance ${a.query}.")
            a.query.isNotBlank() && start(youtube(a.query)) -> Outcome("Je cherche ${a.query} sur YouTube.")
            else -> fail("Aucune appli de musique ne répond à la voix.", "pas d'appli de musique compatible")
        }
    }

    private fun media(key: PhoneAction.MediaKey): Outcome {
        val am = app.getSystemService(AudioManager::class.java) ?: return fail("Son indisponible.", "AudioManager indisponible")
        val code = when (key) {
            PhoneAction.MediaKey.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            PhoneAction.MediaKey.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            PhoneAction.MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            PhoneAction.MediaKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        // Pas de voix par-dessus la musique.
        return Outcome("")
    }

    private fun youtube(query: String) = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))

    private fun webSearch(query: String): Outcome {
        val ok = start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)) ||
            start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
        return if (ok) Outcome("Je cherche $query.") else fail("Aucun navigateur ne répond.", "pas de navigateur")
    }

    // ------------------------------------------------------------ Lampe, volume, réglages

    private fun torch(on: Boolean): Outcome {
        val cm = app.getSystemService(CameraManager::class.java) ?: return fail("Pas de lampe sur ce téléphone.", "pas de flash")
        return try {
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return fail("Pas de lampe sur ce téléphone.", "pas de flash")
            cm.setTorchMode(id, on)
            Outcome(if (on) "Lampe allumée." else "Lampe éteinte.")
        } catch (e: Exception) {
            fail("La lampe est occupée (appareil photo ouvert ?).", "lampe indisponible : ${e.javaClass.simpleName}")
        }
    }

    private fun volume(a: PhoneAction.Volume): Outcome {
        val am = app.getSystemService(AudioManager::class.java) ?: return fail("Son indisponible.", "AudioManager indisponible")
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        return try {
            when {
                a.mute == true -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    Outcome("")
                }
                a.mute == false -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    Outcome("Son rétabli.")
                }
                a.percent != null -> {
                    am.setStreamVolume(stream, (max * a.percent / 100.0).roundToInt().coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
                    Outcome("Volume à ${a.percent} %.")
                }
                else -> {
                    repeat(abs(a.steps)) {
                        am.adjustStreamVolume(stream, if (a.steps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    }
                    Outcome("Volume à ${(100.0 * am.getStreamVolume(stream) / max).roundToInt()} %.")
                }
            }
        } catch (e: SecurityException) {
            start(Intent(Settings.ACTION_SOUND_SETTINGS))
            fail("Android bloque ce réglage du son (mode Ne pas déranger ?) : je t'ouvre les réglages.", "volume refusé par Android")
        }
    }

    private fun ringer(vibrate: Boolean): Outcome {
        val am = app.getSystemService(AudioManager::class.java) ?: return fail("Son indisponible.", "AudioManager indisponible")
        return try {
            am.ringerMode = if (vibrate) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
            Outcome(if (vibrate) "Téléphone en mode vibreur." else "Sonnerie rétablie.")
        } catch (e: SecurityException) {
            start(Intent(Settings.ACTION_SOUND_SETTINGS))
            fail("Android ne me laisse pas changer la sonnerie : je t'ouvre les réglages du son.", "sonnerie refusée par Android")
        }
    }

    private fun settings(panel: PhoneAction.Panel): Outcome {
        val modern = Build.VERSION.SDK_INT >= 29
        val intent = when (panel) {
            PhoneAction.Panel.WIFI -> Intent(if (modern) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
            PhoneAction.Panel.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            PhoneAction.Panel.INTERNET -> Intent(if (modern) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS)
            PhoneAction.Panel.AIRPLANE -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            PhoneAction.Panel.LOCATION -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            PhoneAction.Panel.DISPLAY -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            PhoneAction.Panel.BATTERY -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            PhoneAction.Panel.SOUND -> Intent(if (modern) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS)
            PhoneAction.Panel.DND -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
            PhoneAction.Panel.HOTSPOT -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            PhoneAction.Panel.NFC -> Intent(Settings.ACTION_NFC_SETTINGS)
            PhoneAction.Panel.ALL -> Intent(Settings.ACTION_SETTINGS)
            PhoneAction.Panel.BULLE -> Intent(app, SettingsActivity::class.java)
        }
        if (!start(intent) && !start(Intent(Settings.ACTION_SETTINGS))) return fail("Je n'arrive pas à ouvrir les réglages.", "réglages introuvables")
        return Outcome(
            when (panel) {
                PhoneAction.Panel.WIFI, PhoneAction.Panel.BLUETOOTH, PhoneAction.Panel.INTERNET, PhoneAction.Panel.AIRPLANE ->
                    "Android ne laisse pas une appli changer ça elle-même : je t'ouvre le réglage, un geste suffit."
                PhoneAction.Panel.BULLE -> "Voici mes paramètres."
                else -> "J'ouvre les réglages."
            },
        )
    }

    private fun battery(): Outcome {
        val bm = app.getSystemService(BatteryManager::class.java) ?: return fail("Je n'arrive pas à lire la batterie.", "batterie illisible")
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (level !in 0..100) return fail("Je n'arrive pas à lire la batterie.", "batterie illisible")
        return Outcome("Batterie à $level %" + if (bm.isCharging) ", en charge." else ".")
    }

    // ------------------------------------------------------------ Notes, liste, agenda

    private fun readNotes(): Outcome {
        val notes = notebook.notes()
        if (notes.isEmpty()) return Outcome("Tu n'as aucune note.")
        val last = notes.takeLast(5).reversed().map { it.text.trimEnd('.') }
        val head = if (notes.size == 1) "Tu as une note" else "Tu as ${notes.size} notes" + if (notes.size > 5) ", voici les 5 dernières" else ""
        return Outcome("$head : ${last.joinToString(". ")}.")
    }

    private fun listAdd(items: List<String>): Outcome {
        val added = notebook.addToList(items)
        val already = items.filterNot { i -> added.any { it == i } }
        return when {
            added.isEmpty() -> Outcome("${Spoken.list(items).replaceFirstChar { it.uppercase() }} ${if (items.size > 1) "étaient" else "était"} déjà sur la liste.")
            already.isEmpty() -> Outcome("J'ai ajouté ${Spoken.list(added)} à la liste.")
            else -> Outcome("J'ai ajouté ${Spoken.list(added)} ; ${Spoken.list(already)} y ${if (already.size > 1) "étaient" else "était"} déjà.")
        }
    }

    private fun calendar(a: PhoneAction.CalendarEvent, now: LocalDateTime): Outcome {
        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, a.title)
        a.start?.let {
            val ms = it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + 3_600_000)
        }
        if (!start(intent)) return fail("Aucune appli d'agenda ne répond.", "pas d'appli d'agenda")
        val whenText = a.start?.let { " " + Spoken.moment(it, now.toLocalDate()) }.orEmpty()
        return Outcome("Je prépare « ${a.title} »$whenText : vérifie et enregistre.")
    }
}
