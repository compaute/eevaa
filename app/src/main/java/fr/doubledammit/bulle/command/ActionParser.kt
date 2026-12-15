package fr.doubledammit.bulle.command

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime

/** Action sur le téléphone, comprise sans IA (voix ou clavier). */
sealed interface PhoneAction {
    /** Alarme (`days` : jours de répétition au format de java.util.Calendar, vide = une fois). */
    data class Alarm(val hour: Int, val minute: Int, val label: String?, val days: List<Int> = emptyList(), val tomorrow: Boolean = false) : PhoneAction
    data class Timer(val seconds: Int, val label: String?) : PhoneAction
    data object ShowAlarms : PhoneAction
    data object DismissAlarm : PhoneAction
    data object DismissTimer : PhoneAction

    /** Appel : nom de contact ou numéro. */
    data class Call(val contact: String?, val number: String?, val whatsapp: Boolean = false) : PhoneAction

    /** SMS (ou WhatsApp) pré-rempli : il reste à l'envoyer d'un geste. */
    data class Message(val contact: String?, val number: String?, val body: String, val whatsapp: Boolean = false) : PhoneAction
    data class Navigate(val place: String) : PhoneAction

    /** Musique : recherche (vide = reprendre / lancer la musique), appli voulue (« spotify », « youtube »…). */
    data class PlayMusic(val query: String, val app: String? = null) : PhoneAction
    enum class MediaKey { PLAY, PAUSE, NEXT, PREVIOUS }
    data class Media(val key: MediaKey) : PhoneAction
    data class YouTube(val query: String) : PhoneAction
    data class WebSearch(val query: String) : PhoneAction
    data class Torch(val on: Boolean) : PhoneAction

    /** Volume : `steps` relatifs (+/-), ou `percent`, ou `mute` (couper / remettre). */
    data class Volume(val steps: Int = 0, val percent: Int? = null, val mute: Boolean? = null) : PhoneAction
    data class Ringer(val vibrate: Boolean) : PhoneAction
    enum class Panel { WIFI, BLUETOOTH, INTERNET, AIRPLANE, LOCATION, DISPLAY, BATTERY, SOUND, DND, HOTSPOT, NFC, ALL, BULLE }
    data class OpenSettings(val panel: Panel) : PhoneAction
    data object TellTime : PhoneAction
    data object TellDate : PhoneAction
    data object TellBattery : PhoneAction

    /** Météo : ville (null = celle des paramètres / la dernière), jour (0 aujourd'hui, 1 demain…). */
    data class Weather(val city: String?, val dayOffset: Int, val rainFocus: Boolean) : PhoneAction
    data class Note(val text: String) : PhoneAction
    data object ReadNotes : PhoneAction
    data object ClearNotes : PhoneAction
    data class ListAdd(val items: List<String>) : PhoneAction
    data object ListRead : PhoneAction
    data class ListRemove(val item: String) : PhoneAction
    data object ListClear : PhoneAction

    /** Événement d'agenda pré-rempli (`start` null = l'appli d'agenda demandera la date). */
    data class CalendarEvent(val title: String, val start: LocalDateTime?) : PhoneAction
    data object ShowAgenda : PhoneAction
    data class Camera(val video: Boolean) : PhoneAction

    /** Il manque une précision : Bulle pose `question`, la réponse sera lue précédée de `prefix`. */
    data class NeedMore(val prefix: String, val question: String) : PhoneAction
}

/** Phrase découpée en mots normalisés, chacun relié à sa place dans le texte d'origine. */
class Phrase(val raw: String) {
    class Word(val text: String, val rawStart: Int, val rawEnd: Int, val at: Int)

    val words: List<Word>

    /** Mots normalisés séparés par une espace (minuscules, sans accents ni ponctuation). */
    val t: String

    init {
        val k = keep(raw)
        val list = ArrayList<Word>()
        var at = 0
        for (m in Regex("\\S+").findAll(k)) {
            list += Word(m.value, m.range.first, m.range.last + 1, at)
            at += m.value.length + 1
        }
        words = list
        t = list.joinToString(" ") { it.text }
    }

    /** Texte d'origine (accents, majuscules) qui correspond à la plage `range` de [t]. */
    fun rawOf(range: IntRange): String {
        val inside = words.filter { it.at + it.text.length > range.first && it.at <= range.last }
        if (inside.isEmpty()) return ""
        return raw.substring(inside.first().rawStart, inside.last().rawEnd).trim().trimEnd('.', '!', '?', ',', ';', ':')
    }

    /** Texte d'origine des mots `from` (inclus) à `to` (exclu). */
    fun rawWords(from: Int, to: Int): String {
        if (from >= to || from >= words.size) return ""
        return raw.substring(words[from].rawStart, words[minOf(to, words.size) - 1].rawEnd).trim().trimEnd('.', '!', '?', ',', ';', ':')
    }

    /** Indice du mot qui commence à la position `at` de [t] (ou du suivant). */
    fun wordIndexAt(at: Int): Int = words.indexOfFirst { it.at >= at }.let { if (it < 0) words.size else it }

    companion object {
        private val PUNCT = "’'\\-_,.!?;:\"«»()[]"

        /** Normalisation qui garde la longueur du texte : chaque caractère reste à sa place. */
        fun keep(raw: String): String {
            val sb = StringBuilder(raw.length)
            for (c in raw) {
                val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
                val ch = if (base.length == 1) base[0] else c
                sb.append(if (ch in PUNCT || ch.isWhitespace()) ' ' else ch.lowercaseChar())
            }
            return sb.toString()
        }
    }
}

/**
 * Ordres du téléphone compris localement, instantanément et sans réseau : réveil, minuteur, rappel,
 * appel, SMS, itinéraire, musique, YouTube, recherche, lampe, volume, réglages, heure, date,
 * batterie, météo, notes, liste de courses, agenda, photo. Tolère les approximations de la dictée
 * hors ligne (« appel maman », « ajout du lait », « mais un minuteur »). Calcul pur, testable.
 */
object ActionParser {
    private const val MAX_LENGTH = 320
    private const val POLITE = "(?: (?:stp|s il te plait|s il vous plait|merci|steuplait|bulle))*"

    fun parse(raw: String, today: LocalDate = LocalDate.now()): PhoneAction? {
        if (raw.length > MAX_LENGTH) return null
        val p = Phrase(raw)
        val t = stripLead(p.t)
        if (t.isEmpty()) return null
        return reminder(p, t, today)
            ?: timer(p, t)
            ?: alarm(t, today)
            ?: message(p, t)
            ?: call(p, t)
            ?: navigation(p, t)
            ?: youtube(p, t)
            ?: webSearch(p, t)
            ?: media(t)
            ?: music(p, t)
            ?: torch(t)
            ?: volume(t)
            ?: settings(t)
            ?: clockQuestions(t)
            ?: weather(p, t, today)
            ?: shoppingList(p, t)
            ?: camera(t)
            ?: notes(p, t)
            ?: calendar(p, t, today)
    }

    /** Formules d'appel et de politesse en tête (« bulle », « est-ce que tu peux », « stp »). */
    private fun stripLead(t: String): String {
        var s = t
        val lead = Regex(
            "^(?:(?:bulle|he|eh|hey|ok|dis bulle|dit bulle|alors|euh|bon|stp|s il te plait|est ce que|est ce qu|tu peux|tu pourrais|peux tu|pourrais tu|" +
                "je veux que tu|je voudrais que tu|j aimerais que tu|merci de|tu veux bien|veux tu|il faut|faut)\\s+)+",
        )
        s = s.replace(lead, "")
        return s.replace(Regex("$POLITE$"), "").trim()
    }

    private fun has(t: String, pattern: String) = Regex(pattern).containsMatchIn(t)

    /** Nettoie un texte extrait : guillemets, ponctuation finale, politesse. */
    private fun clean(s: String) = s.trim().trim('"', '«', '»', '“', '”', '\'', ' ')
        .replace(Regex("(?i)\\s*(?:,?\\s*(?:stp|s'il te pla[iî]t|merci))+$"), "").trim().trimEnd('.', '!', '?', ',')

    // ------------------------------------------------------------ Réveil, minuteur, rappel

    private val reminderVerb = Regex("\\b(?:rappelle|rappel|rappelles|rappeler|fais moi penser|fait moi penser|n oublie pas de me rappeler)(?: moi| nous)?\\b")

    private fun reminder(p: Phrase, t: String, today: LocalDate): PhoneAction? {
        val m = reminderVerb.find(t) ?: return null
        // « rappelle maman » = appel, pas rappel.
        if (!Regex("\\b(?:moi|nous|fais moi|fait moi|me rappeler)\\b").containsMatchIn(m.value)) return null
        val start = p.wordIndexAt(offsetIn(p.t, t) + m.range.last + 1)
        val rest = p.words.subList(start, p.words.size).map { it.text }
        val head = TimeParser.headLength(rest)
        val tail = if (head == 0) TimeParser.tailLength(rest) else 0
        val from = start + head
        val to = p.words.size - tail
        var label = p.rawWords(from, to)
        label = label.replace(Regex("^(?i)(?:de |d['’ ]|qu['’ ]|que |a |à |pour )"), "")
        label = clean(label)
        val timeText = rest.take(head).joinToString(" ") + " " + rest.takeLast(tail).joinToString(" ")
        val seconds = if (Regex("\\b(dans|pendant)\\b").containsMatchIn(timeText)) TimeParser.duration(timeText) else null
        val clock = if (seconds == null) TimeParser.clock(timeText) else null
        val what = label.ifBlank { "Rappel" }
        return when {
            seconds != null -> PhoneAction.Timer(seconds, what)
            clock != null -> alarmAt(clock, what, timeText, today)
            label.isNotBlank() -> PhoneAction.NeedMore("rappelle-moi de $label ", "Quand est-ce que je te le rappelle ?")
            else -> PhoneAction.NeedMore("rappelle-moi de ", "De quoi je dois te rappeler, et quand ?")
        }
    }

    private fun alarmAt(clock: TimeParser.Clock, label: String?, timeText: String, today: LocalDate): PhoneAction.Alarm {
        val day = TimeParser.day(timeText, today)
        return PhoneAction.Alarm(clock.hour, clock.minute, label, repeatDays(timeText), tomorrow = day != null && day.isAfter(today))
    }

    /** « tous les jours », « en semaine », « le week-end », « tous les lundis » (Calendar : dimanche = 1). */
    private fun repeatDays(t: String): List<Int> = when {
        has(t, "\\btous les jours\\b|\\bchaque jour\\b") -> (1..7).toList()
        has(t, "\\ben semaine\\b|\\bdu lundi au vendredi\\b|\\bles jours de semaine\\b") -> listOf(2, 3, 4, 5, 6)
        has(t, "\\b(?:le|les|tous les) week ?ends?\\b") -> listOf(7, 1)
        else -> listOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi").mapIndexedNotNull { i, d ->
            if (has(t, "\\b(?:tous les|chaque) ${d}s?\\b")) i + 1 else null
        }
    }

    private fun timer(p: Phrase, t: String): PhoneAction? {
        if (has(t, "^(?:annule|arrete|stoppe|supprime|coupe|enleve)s? (?:le |la |mon |ma )?(?:minuteur|minuterie|chrono|compte a rebours|timer)\\b")) {
            return PhoneAction.DismissTimer
        }
        val explicit = has(t, "\\b(?:minuteur|minuterie|chrono|chronometre|compte a rebours|timer)\\b")
        val warn = has(t, "\\b(?:previens|sonne|bipe|avertis|alerte|reveille|reveil)\\b.*\\bdans\\b")
        if (!explicit && !warn) return null
        val seconds = TimeParser.duration(t)
            ?: return if (explicit) PhoneAction.NeedMore("minuteur de ", "Pour combien de temps ?") else null
        // « minuteur pour les pâtes de 10 minutes » : « les pâtes » devient le nom du minuteur.
        val label = Regex("\\bpour ((?:les |le |la |l |mes |mon |ma )?[a-z][a-z ]{1,30}?)(?= (?:de|dans|pendant) |$)").find(t)
            ?.takeIf { TimeParser.duration(it.groupValues[1]) == null }
            ?.groups?.get(1)?.range
            ?.let { r -> clean(p.rawOf(IntRange(offsetIn(p.t, t) + r.first, offsetIn(p.t, t) + r.last))) }
        return PhoneAction.Timer(seconds, label?.ifBlank { null })
    }

    private fun alarm(t: String, today: LocalDate): PhoneAction? {
        if (has(t, "^(?:annule|arrete|stoppe|supprime|coupe|enleve|desactive|eteins)s? (?:l |le |la |mon |ma )?(?:alarme|reveil)\\b")) {
            return PhoneAction.DismissAlarm
        }
        if (has(t, "\\b(?:mes alarmes|quelles alarmes|les alarmes|liste des alarmes|montre (?:moi )?(?:les |mes )?reveils?)\\b") &&
            !has(t, "\\b(?:mets|met|regle|programme|cree|ajoute)\\b")
        ) {
            return PhoneAction.ShowAlarms
        }
        val wake = has(t, "^(?:reveille|reveil|reveilles|reveiller)(?: moi| nous)?\\b")
        val alarm = has(t, "\\b(?:alarme|reveil|reveille matin|sonnerie)\\b") &&
            has(t, "\\b(?:mets|met|mettre|regle|regler|programme|programmer|cree|creer|ajoute|ajout|active|alarme|reveil|nouvelle|une)\\b")
        if (!wake && !alarm) return null
        val clock = TimeParser.clock(t) ?: return PhoneAction.NeedMore("réveille-moi à ", "À quelle heure ?")
        val day = TimeParser.day(t, today)
        return PhoneAction.Alarm(clock.hour, clock.minute, null, repeatDays(t), tomorrow = day != null && day.isAfter(today))
    }

    // ------------------------------------------------------------ Appels et messages

    private val messageRegex = Regex(
        "^(?:envoie|envoi|envoyer|envoies|ecris|ecrit|ecrire|ecrire un|redige)(?: un| une)?(?: (?:message|messages|sms|texto|mot|petit mot|whatsapp))?(?: whatsapp)?" +
            "(?: (?:sur|par) whatsapp)? (?:a|au|aux|pour) (.+?)" +
            "(?:(?: (?:sur|par) whatsapp)?(?: (?:pour (?:lui |leur )?dire|pour dire|disant|en disant|qui dit|avec|que|qu)(?: que| qu)? (.+))?)$",
    )

    private val tellRegex = Regex("^(?:dis|dit|previens|previens)(?: a| au) (.+?) (?:que|qu) (.+)$")

    private fun message(p: Phrase, t: String): PhoneAction? {
        if (has(t, "^(?:envoie|envoi|envoyer|ecris|ecrire)(?: un| une)? (?:message|sms|texto|whatsapp)(?: whatsapp)?$")) {
            return PhoneAction.NeedMore("envoie un message à ", "À qui ?")
        }
        val m = messageRegex.find(t) ?: tellRegex.find(t) ?: return null
        val off = offsetIn(p.t, t)
        val whatsapp = has(t, "\\bwhatsapp\\b")
        val target = p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) })
            .replace(Regex("(?i)\\s+(?:sur|par) whatsapp$"), "")
        val bodyRange = m.groups[2]?.range
        val body = bodyRange?.let { clean(p.rawOf(IntRange(off + it.first, off + it.last))) }.orEmpty()
        val number = digitsOf(m.groupValues[1])
        val contact = if (number == null) clean(target).removePrefix("à ").ifBlank { null } else null
        if (contact == null && number == null) return null
        if (body.isBlank()) {
            val who = contact ?: number
            return PhoneAction.NeedMore(
                (if (whatsapp) "envoie un message WhatsApp à $who disant " else "envoie un message à $who disant "),
                "Qu'est-ce que je lui écris ?",
            )
        }
        return PhoneAction.Message(contact, number, body.replaceFirstChar { it.uppercase() }, whatsapp)
    }

    private val callRegex = Regex(
        "^(?:appelle|appel|appeler|appelles|rappelle|rappelles|telephone|telephoner|tel|compose|composer|fais|fait)" +
            "(?: (?:a|au|le|la|les|l))? (.+?)(?: (?:sur|par|avec|en) (whatsapp|video))?$",
    )

    private fun call(p: Phrase, t: String): PhoneAction? {
        if (has(t, "^(?:appelle|appel|appeler|telephone|passe un coup de fil|passe un appel)$")) return PhoneAction.NeedMore("appelle ", "Qui dois-je appeler ?")
        val m = callRegex.find(t) ?: return null
        val target = m.groupValues[1]
        // « appelle-moi Bubu » (surnom), « fais une photo » : pas un appel.
        if (target.startsWith("moi ") || target == "moi") return null
        if (t.startsWith("fais") || t.startsWith("fait")) {
            if (!Regex("^(?:le |la )?(?:\\d+|[a-z ]+)$").matches(target) || digitsOf(target) == null) return null
        }
        val whatsapp = m.groupValues[2] == "whatsapp"
        val number = digitsOf(target)
        if (number != null) return PhoneAction.Call(null, number, whatsapp)
        val off = offsetIn(p.t, t)
        val name = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) }))
        if (name.isBlank() || name.split(' ').size > 4) return null
        return PhoneAction.Call(name, null, whatsapp)
    }

    /** Numéro dicté s'il y en a un (au moins 3 chiffres : « le 15 », « le 112 », « 06 12… »). */
    private fun digitsOf(target: String): String? {
        val words = target.split(' ')
        val numeric = words.count { FrenchNumbers.isNumberWord(it) || it == "zero" }
        if (numeric == 0 || numeric < words.size - 2) return null
        val d = FrenchNumbers.phoneDigits(target) ?: return null
        return if (d.count { it.isDigit() } >= 2) d else null
    }

    // ------------------------------------------------------------ Itinéraire, musique, recherches

    private val navRegexes = listOf(
        Regex("^(?:emmene|amene|conduis|guide|guides|ramene|mene)(?: moi| nous)? (?:a|au|aux|vers|jusqu a|chez|a la|en) (.+)$"),
        Regex("^(?:itineraire|itineraires|trajet|route|chemin|direction|directions|navigation|gps)(?: le plus rapide)? (?:pour aller |pour |vers |jusqu a |a |au |aux |chez |de )?(.+)$"),
        Regex("^(?:comment|par ou)(?: est ce que)? (?:aller|je vais|on va|se rendre|me rendre|je me rends|y aller) (?:a|au|aux|chez|jusqu a|en|vers) (.+)$"),
        Regex("^(?:lance|demarre|ouvre)(?: la| le)? (?:navigation|gps|itineraire|guidage) (?:pour|vers|jusqu a|a|au|aux|chez) (.+)$"),
    )

    private fun navigation(p: Phrase, t: String): PhoneAction? {
        for (r in navRegexes) {
            val m = r.find(t) ?: continue
            val off = offsetIn(p.t, t)
            val place = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) }))
            if (place.isNotBlank()) return PhoneAction.Navigate(place)
        }
        return null
    }

    private fun youtube(p: Phrase, t: String): PhoneAction? {
        val m = Regex(
            "^(?:cherche|recherche|trouve|mets|met|lance|joue|montre|regarde|ouvre)(?: moi)?(?: (?:la|une|des|les) videos?(?: de| d)?)? (.+?) (?:sur|dans|avec) youtube$",
        ).find(t) ?: Regex("^youtube (?:cherche |recherche )?(.+)$").find(t) ?: return null
        val off = offsetIn(p.t, t)
        val q = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) }))
        return if (q.isBlank()) null else PhoneAction.YouTube(q)
    }

    private fun webSearch(p: Phrase, t: String): PhoneAction? {
        val m = Regex("^(?:cherche|recherche|google|googlise|trouve)(?: moi)? (.+?) (?:sur|dans) (?:internet|google|le web|le net|chrome|le navigateur)$").find(t)
            ?: Regex("^(?:cherche|recherche|fais une recherche)(?: moi)? (?:sur|dans) (?:internet|google|le web|le net) (?:sur |pour |de )?(.+)$").find(t)
            ?: return null
        val off = offsetIn(p.t, t)
        val q = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) }))
        return if (q.isBlank()) null else PhoneAction.WebSearch(q)
    }

    private fun media(t: String): PhoneAction? = when {
        has(t, "^(?:pause|mets en pause|met en pause|mettre en pause|pause la musique|mets la musique en pause|stop la musique|arrete la musique|coupe la musique|arrete la lecture|stoppe la musique|arrete la chanson)$") ->
            PhoneAction.Media(PhoneAction.MediaKey.PAUSE)
        has(t, "^(?:reprends|reprend|relance|remets|continue|play)(?: la musique| la lecture| la chanson)?$|^(?:enleve|retire) la pause$") ->
            PhoneAction.Media(PhoneAction.MediaKey.PLAY)
        has(t, "^(?:(?:chanson|piste|musique|titre|morceau) suivante?|suivante?|passe a la suivante|passe la chanson|change de chanson|zappe|next|chanson d apres)$") ->
            PhoneAction.Media(PhoneAction.MediaKey.NEXT)
        has(t, "^(?:(?:chanson|piste|musique|titre|morceau) precedente?|precedente?|reviens a la precedente|remets la precedente|chanson d avant)$") ->
            PhoneAction.Media(PhoneAction.MediaKey.PREVIOUS)
        else -> null
    }

    private fun music(p: Phrase, t: String): PhoneAction? {
        val app = when {
            has(t, "\\bsur spotify\\b") -> "spotify"
            has(t, "\\bsur deezer\\b") -> "deezer"
            has(t, "\\bsur youtube music\\b") -> "youtube music"
            else -> null
        }
        val tt = t.replace(Regex(" sur (?:spotify|deezer|youtube music)$"), "")
        val verbs = "(?:mets|met|mettre|joue|jouer|lance|lancer|passe|ecoute|ecouter|demarre)"
        val generic = Regex("^$verbs(?: moi)?(?: (?:de la|la|une|un peu de|ma|mes|des|du))? (?:musique|zik|zic|playlist|playlists|chanson|chansons|radio)(?: (?:de|d|du|des|par) (.+))?$").find(tt)
        if (generic != null) {
            val q = generic.groups[1]?.let { g -> clean(p.rawOf(IntRange(offsetIn(p.t, t) + g.range.first, offsetIn(p.t, t) + g.range.last))) }.orEmpty()
            return PhoneAction.PlayMusic(q, app)
        }
        // « joue du Daft Punk », « mets du Stromae », « joue Bohemian Rhapsody de Queen ».
        val artist = Regex("^(?:mets|met|joue|jouer|lance|passe|ecoute) (?:du|de la|des|de l|un peu de) (.+)$").find(tt)
            ?: Regex("^$verbs(?: moi)? (?:la chanson|le morceau|le titre|l album de|l album|la playlist|le son) (.+)$").find(tt)
            ?: Regex("^(?:joue|jouer)(?: moi)? (.+)$").find(tt)
            ?: return null
        val raw = artist.groupValues[1]
        // « joue avec moi », « joue à un jeu » : pas de la musique.
        if (Regex("^(?:avec|a|au|aux|en|contre|un jeu|une partie|le jeu|aux cartes|moi)\\b").containsMatchIn(raw)) return null
        val q = clean(p.rawOf(artist.groups[1]!!.range.let { IntRange(offsetIn(p.t, t) + it.first, offsetIn(p.t, t) + it.last) }))
        if (q.isBlank()) return null
        return PhoneAction.PlayMusic(q, app)
    }

    // ------------------------------------------------------------ Lampe, volume, réglages

    private fun torch(t: String): PhoneAction? {
        val thing = "(?:la |le |ta |ma )?(?:lampe(?: torche)?|torche|flash|lumiere(?: du telephone| du portable)?)"
        return when {
            has(t, "^(?:eteins|eteint|eteindre|desactive|coupe|ferme|arrete|enleve)s? $thing$") -> PhoneAction.Torch(false)
            has(t, "^(?:allume|allumer|active|ouvre|mets|met)s? $thing$|^(?:lampe torche|torche|mode lampe|lampe|la lampe)$") -> PhoneAction.Torch(true)
            else -> null
        }
    }

    private fun volume(t: String): PhoneAction? {
        val sound = "(?:le son|le volume|la musique|ta voix|le son du telephone)"
        Regex("^(?:mets |met |regle |monte |baisse )?(?:le )?(?:son|volume)(?: a| au)? (\\d+)(?: pour ?(?:cent|100)| %)?$").find(FrenchNumbers.digitize(t))?.let {
            return PhoneAction.Volume(percent = it.groupValues[1].toInt().coerceIn(0, 100))
        }
        return when {
            has(t, "^(?:mode )?(?:silencieux|vibreur|silence)$|^(?:mets|met|passe)(?: le telephone| toi)? (?:en|sur) (?:mode )?(?:silencieux|vibreur|silence)$") ->
                PhoneAction.Ringer(vibrate = true)
            has(t, "^(?:mode )?(?:sonnerie|normal)$|^(?:mets|met|remets|passe)(?: le telephone)? (?:en|sur) (?:mode )?(?:sonnerie|normal)$|^(?:enleve|desactive) (?:le )?(?:mode )?(?:silencieux|vibreur)$") ->
                PhoneAction.Ringer(vibrate = false)
            has(t, "^(?:coupe|couper|mute|enleve) (?:le son|le volume)$") -> PhoneAction.Volume(mute = true)
            has(t, "^(?:remets|remet|rallume|reactive|retablis) (?:le son|le volume)$") -> PhoneAction.Volume(mute = false)
            has(t, "^(?:mets|met|monte) $sound (?:a fond|au maximum|au max)$|^(?:volume|son) (?:a fond|au maximum|au max)$") -> PhoneAction.Volume(percent = 100)
            has(t, "^(?:mets|met|baisse) $sound (?:au minimum|au min|tout bas)$") -> PhoneAction.Volume(percent = 10)
            has(t, "^(?:monte|monter|augmente|augmenter|hausse|remonte|pousse)(?: un peu)? $sound(?: un peu)?$|^(?:plus fort|parle plus fort|encore plus fort|un peu plus fort|mets plus fort)$|^(?:mets|met) $sound plus fort$") ->
                PhoneAction.Volume(steps = 2)
            has(t, "^(?:baisse|baisser|diminue|diminuer|descends|reduis|reduit)(?: un peu)? $sound(?: un peu)?$|^(?:moins fort|parle moins fort|un peu moins fort|mets moins fort)$|^(?:mets|met) $sound moins fort$") ->
                PhoneAction.Volume(steps = -2)
            else -> null
        }
    }

    private fun settings(t: String): PhoneAction? {
        val verb = "^(?:ouvre|ouvrir|affiche|montre|va dans|vas dans|active|activer|desactive|desactiver|allume|eteins|coupe|mets|met|enleve|lance|reglages? du|parametres? du|parametres? de la|reglages? de la)?(?: moi)?(?: le| la| les| l| mes| mon| ma)? ?"
        if (has(t, "^(?:ouvre|affiche|montre|va dans)(?: moi)? (?:tes|les|mes) (?:parametres|reglages)(?: de bulle)?$|^(?:parametres|reglages) de bulle$") && has(t, "\\btes\\b|\\bbulle\\b")) {
            return PhoneAction.OpenSettings(PhoneAction.Panel.BULLE)
        }
        val panels = listOf(
            "(?:wifi|wi fi)" to PhoneAction.Panel.WIFI,
            "bluetooth" to PhoneAction.Panel.BLUETOOTH,
            "(?:donnees mobiles|donnees|4g|5g|internet|connexion|reseau mobile)" to PhoneAction.Panel.INTERNET,
            "mode avion" to PhoneAction.Panel.AIRPLANE,
            "(?:gps|localisation)" to PhoneAction.Panel.LOCATION,
            "(?:luminosite|ecran|affichage|mode sombre|theme sombre)" to PhoneAction.Panel.DISPLAY,
            "(?:economiseur de batterie|economie d energie|mode economie|parametres de la batterie|reglages de la batterie)" to PhoneAction.Panel.BATTERY,
            "(?:ne pas deranger|mode ne pas deranger)" to PhoneAction.Panel.DND,
            "(?:point d acces|partage de connexion|hotspot|modem)" to PhoneAction.Panel.HOTSPOT,
            "nfc" to PhoneAction.Panel.NFC,
            "(?:reglages du son|parametres du son|reglages audio|volume de la sonnerie)" to PhoneAction.Panel.SOUND,
            "(?:parametres|reglages)(?: du telephone)?" to PhoneAction.Panel.ALL,
        )
        for ((words, panel) in panels) {
            if (Regex("$verb$words(?: du telephone)?$").matches(t)) return PhoneAction.OpenSettings(panel)
        }
        return null
    }

    private fun clockQuestions(t: String): PhoneAction? {
        val ask = "^(?:(?:dis moi|tu peux me dire|tu sais|donne moi|c est|tu as) )?"
        return when {
            has(t, "$ask(?:quelle heure (?:est il|il est|c est|est ce)|il est quelle heure|l heure|c est quelle heure|quelle heure)(?: (?:maintenant|actuellement|la))?$") ->
                PhoneAction.TellTime
            has(t, "$ask(?:quel jour (?:on est|sommes nous|est on|est ce|c est|nous sommes|on est aujourd hui)|on est quel jour|quelle (?:est la )?date|la date|c est quel jour|quel jour|on est le combien|nous sommes le combien)(?: (?:aujourd hui|d aujourd hui|maintenant))?$") ->
                PhoneAction.TellDate
            has(t, "^(?:(?:quel est |c est quoi |dis moi |donne moi )?(?:le )?niveau de (?:la )?batterie|(?:il (?:me|te) )?reste combien de batterie|combien (?:de|il reste de) batterie|batterie|ma batterie|il me reste combien|(?:la )?batterie est a combien|j ai combien de batterie|t as combien de batterie|tu as combien de batterie)$") ->
                PhoneAction.TellBattery
            else -> null
        }
    }

    // ------------------------------------------------------------ Météo

    private val weatherWords = Regex(
        "\\b(?:meteo|quel temps|temps qu il fait|temps qu il va faire|temps fait il|temps va t il faire|temps fera t il|il va pleuvoir|va t il pleuvoir|" +
            "il pleut|pleuvoir|pluie|parapluie|temperature|il fait combien|combien il fait|combien de degres|il fait (?:beau|froid|chaud)|fait il (?:beau|froid|chaud)|va faire (?:beau|froid|chaud)|neiger|neige|degres dehors|previsions)\\b",
    )

    private fun weather(p: Phrase, t: String, today: LocalDate): PhoneAction? {
        if (!weatherWords.containsMatchIn(t)) return null
        // « météo » au milieu d'une vraie question (« explique la météo spatiale ») : pour l'IA.
        if (t.split(' ').size > 16) return null
        val day = (TimeParser.day(t, today)?.let { (it.toEpochDay() - today.toEpochDay()).toInt() } ?: 0).coerceIn(0, 6)
        return PhoneAction.Weather(city(p, t), day, rainFocus(t))
    }

    /** Ville de la météo : les mots après « à / de / pour / météo… », jusqu'à un mot de temps ; la dernière trouvée. */
    private fun city(p: Phrase, t: String): String? {
        val first = p.wordIndexAt(offsetIn(p.t, t))
        val words = p.words.map { it.text }
        var city: String? = null
        for (i in first until words.size) {
            if (words[i] !in placeIntro) continue
            val s = i + 1
            var e = s
            while (e < words.size && words[e] !in placeEnd && !TimeParser.isStrongTimeWord(words[e]) && e - s < 5) e++
            // Le lieu ne peut pas être fait que de petits mots (« de la », « le »).
            if ((s until e).any { words[it] !in placeGlue }) city = clean(p.rawWords(s, e))
        }
        return city?.ifBlank { null }
    }

    private val placeIntro = setOf("a", "au", "aux", "pour", "sur", "de", "du", "d", "en", "meteo", "vers")
    private val placeEnd = setOf(
        "a", "au", "aux", "pour", "en", "demain", "aujourd", "hui", "ce", "cet", "cette", "semaine", "week", "end", "weekend",
        "prochain", "prochains", "prochaine", "jours", "jour", "soir", "matin", "apres", "il", "fait", "va", "t", "faire",
        "pleuvoir", "est", "sera", "meteo", "temps", "maintenant", "dehors", "ici", "stp", "merci", "prevue", "prevu",
        "previsions", "prevision", "temperature", "quel", "quelle", "chez", "moi", "nuit", "y", "aura",
    )
    private val placeGlue = setOf("de", "du", "d", "la", "le", "les", "l", "des", "sur", "sous", "en")

    private fun rainFocus(t: String) = has(t, "\\b(?:pleuvoir|pluie|parapluie|il pleut|neiger|neige)\\b")

    // ------------------------------------------------------------ Notes, liste, agenda, photo

    private val listWords = "(?:la|ma|notre) liste(?: de| des)?(?: courses?| commissions| achats)?"

    private fun shoppingList(p: Phrase, t: String): PhoneAction? {
        val off = offsetIn(p.t, t)
        Regex("^(?:ajoute|ajout|ajouter|rajoute|rajout|mets|met|mettre|note|inscris|ecris) (.+?) (?:a|sur|dans|en) $listWords$").find(t)?.let { m ->
            val raw = p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) })
            val items = raw.split(Regex("\\s*,\\s*|\\s+(?:et|puis|plus|aussi)\\s+")).map(::clean).filter { it.isNotBlank() }
            if (items.isNotEmpty()) return PhoneAction.ListAdd(items)
        }
        Regex("^(?:enleve|retire|supprime|barre|efface|raye) (.+?) (?:de|sur|dans) $listWords$").find(t)?.let { m ->
            val item = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(off + it.first, off + it.last) }))
            if (item.isNotBlank()) return PhoneAction.ListRemove(item)
        }
        if (has(t, "^(?:vide|efface|supprime|reinitialise|remets a zero|nettoie)(?: toute)? $listWords$")) return PhoneAction.ListClear
        if (has(t, "^(?:(?:qu est ce qu il y a|qu est ce qui est|quoi|il y a quoi|qu y a t il|qu est ce que j ai) (?:sur|dans) $listWords|(?:lis|lire|dis|donne|montre|rappelle)(?: moi)? $listWords|$listWords)$")) {
            return PhoneAction.ListRead
        }
        return null
    }

    private fun notes(p: Phrase, t: String): PhoneAction? {
        if (has(t, "^(?:efface|supprime|vide|oublie|jette)(?: toutes)? (?:mes|les|tes) notes$")) return PhoneAction.ClearNotes
        if (has(t, "^(?:(?:lis|lire|dis|donne|montre|rappelle|relis)(?: moi)? (?:mes|les|tes) notes|qu est ce que (?:j ai|tu as) note|mes notes|(?:quelles sont )?mes notes)$")) {
            return PhoneAction.ReadNotes
        }
        // « écris un poème », « enregistre une vidéo » ne sont pas des notes : seuls les verbes de mémoire comptent.
        val m = Regex("^(?:note|noter|prends note|prend note|prends en note|retiens|souviens toi|garde en memoire|memorise)(?: (?:que|qu|ceci|ca|cela|de|d))? (.+)$").find(t)
            ?: return null
        val text = clean(p.rawOf(m.groups[1]!!.range.let { IntRange(offsetIn(p.t, t) + it.first, offsetIn(p.t, t) + it.last) }))
        return if (text.isBlank()) null else PhoneAction.Note(text.replaceFirstChar { it.uppercase() })
    }

    private fun calendar(p: Phrase, t: String, today: LocalDate): PhoneAction? {
        if (has(t, "^(?:(?:ouvre|montre|affiche)(?: moi)? (?:mon |l |le )?(?:agenda|calendrier|planning)|qu est ce que j ai de prevu(?: .*)?|mon agenda|mon planning)$")) {
            return PhoneAction.ShowAgenda
        }
        val m = Regex(
            "^(?:(?:ajoute|ajout|ajouter|cree|creer|mets|met|note|programme|planifie|prends|prend|enregistre|cale|inscris)(?: moi)?(?: un| une)? )?" +
                "(rendez vous medical|rendez vous|rdv|evenement|reunion|seance|entretien)\\b(.*)$",
        ).find(t) ?: return null
        val kind = m.groupValues[1]
        val rest = m.groups[2]!!.range
        val off = offsetIn(p.t, t)
        val from = p.wordIndexAt(off + rest.first)
        var words = p.words.subList(from, p.words.size).map { it.text }
        // « dans mon agenda » n'est pas le titre.
        var cut = words.size
        val agenda = words.joinToString(" ").let { Regex(" ?(?:dans|sur|a) (?:mon|l|le) (?:agenda|calendrier|planning)").find(it) }
        if (agenda != null) cut = words.joinToString(" ").substring(0, agenda.range.first).split(' ').filter { it.isNotEmpty() }.size
        words = words.take(cut)
        val head = TimeParser.headLength(words)
        val tail = if (head < words.size) TimeParser.tailLength(words.drop(head)) else 0
        val timeText = (words.take(head) + words.takeLast(tail)).joinToString(" ")
        val titleRaw = clean(p.rawWords(from + head, from + words.size - tail))
        val base = when (kind) {
            "rdv", "rendez vous" -> "Rendez-vous"
            "rendez vous medical" -> "Rendez-vous médical"
            "evenement" -> "Événement"
            "reunion" -> "Réunion"
            "seance" -> "Séance"
            "cours" -> "Cours"
            else -> "Entretien"
        }
        val title = if (titleRaw.isBlank()) base else "$base $titleRaw".replace(Regex("\\s+"), " ")
        val day = TimeParser.day(timeText, today)
        val clock = TimeParser.clock(timeText)
        val start = when {
            clock != null -> (day ?: today).atTime(clock.hour, clock.minute)
            day != null -> day.atTime(9, 0)
            else -> null
        }
        return PhoneAction.CalendarEvent(title, start)
    }

    private fun camera(t: String): PhoneAction? {
        if (has(t, "\\b(?:galerie|analyse|importe|choisis|ecran|capture)\\b")) return null
        return when {
            has(t, "^(?:(?:prends|prend|fais|fait|filme|lance|commence)(?: moi)? (?:une )?(?:video|film)|filme|enregistre une video|mode video)$") ->
                PhoneAction.Camera(video = true)
            has(t, "^(?:(?:prends|prend|fais|fait)(?: moi)?(?: une| un)? (?:photo|selfie|photographie)|(?:ouvre|lance|allume|demarre)(?: l| la)? (?:appareil photo|camera|photo)|appareil photo|camera|selfie|cheese)$") ->
                PhoneAction.Camera(video = false)
            else -> null
        }
    }

    /** Position de `sub` (fin de la phrase après les formules de tête) dans `full`. */
    private fun offsetIn(full: String, sub: String): Int = full.indexOf(sub).coerceAtLeast(0)
}
