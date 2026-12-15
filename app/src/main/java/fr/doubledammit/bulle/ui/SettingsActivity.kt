package fr.doubledammit.bulle.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import fr.doubledammit.bulle.audio.ModelDownloads
import fr.doubledammit.bulle.audio.ModelStore
import fr.doubledammit.bulle.audio.OfflineListener
import fr.doubledammit.bulle.audio.OfflineModel
import fr.doubledammit.bulle.audio.OfflineModels
import fr.doubledammit.bulle.core.FailureLog
import fr.doubledammit.bulle.core.Notebook
import fr.doubledammit.bulle.improve.SelfImprove
import fr.doubledammit.bulle.system.ScreenshotService
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.text.InputType
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import fr.doubledammit.bulle.BuildConfig
import fr.doubledammit.bulle.audio.LocalTts
import fr.doubledammit.bulle.audio.MistralTts
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.cleanApiKey
import fr.doubledammit.bulle.core.MainProvider
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.voiceStyle
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Intensity
import fr.doubledammit.bulle.core.Personality
import fr.doubledammit.bulle.core.SettingsStore
import fr.doubledammit.bulle.system.OverlayService
import fr.doubledammit.bulle.system.Updater

/** Paramètres : clés API (chiffrées), modèles, routage, promenade, voix. */
class SettingsActivity : Activity() {
    private lateinit var store: SettingsStore
    private lateinit var speaker: Speaker
    private val handler = Handler(Looper.getMainLooper())

    /** Lignes d'état des modèles hors ligne (texte + bouton de téléchargement). */
    private val modelRows = ArrayList<Triple<OfflineModel, TextView, TextView>>()
    private lateinit var earsDiag: TextView
    private lateinit var contactsStatus: TextView

    /** État des téléchargements et de l'écoute rafraîchi tant que l'écran est visible. */
    private val ticker = object : Runnable {
        override fun run() {
            refreshOffline()
            refreshContacts()
            handler.postDelayed(this, 700)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        speaker.shutdown()
        super.onDestroy()
    }

    private fun refreshOffline() {
        for ((m, status, button) in modelRows) {
            val installed = ModelStore.isInstalled(this, m)
            val state = ModelDownloads.state(m)
            status.text = when {
                installed -> "${m.label} : installée ✓"
                state is ModelDownloads.State.Running -> "${m.label} : ${state.step} ${state.percent} %"
                state is ModelDownloads.State.Failed -> "${m.label} : échec — ${state.message}"
                else -> "${m.label} : pas encore installée (${m.sizeMb} Mo à télécharger une fois)"
            }
            status.setTextColor(
                when {
                    installed -> Palette.NEON_GREEN
                    state is ModelDownloads.State.Failed -> Palette.ALERT
                    else -> Palette.TEXT
                },
            )
            button.visibility = if (installed || state is ModelDownloads.State.Running) View.GONE else View.VISIBLE
            button.text = if (state is ModelDownloads.State.Failed) "Réessayer" else "Télécharger (${m.sizeMb} Mo)"
        }
        val heard = OfflineListener.lastHeard
        val ago = (System.currentTimeMillis() - OfflineListener.lastHeardAt) / 1000
        earsDiag.text = buildString {
            append("Dernière phrase comprise hors ligne : ")
            append(if (heard.isBlank()) "aucune pour l'instant" else "« $heard » (il y a ${formatAgo(ago)})")
            if (OfflineListener.lastWakeConfidence > 0) {
                append("\nConfiance du dernier « Bulle » : ${(OfflineListener.lastWakeConfidence * 100).toInt()} %")
            }
            OfflineListener.lastError?.let { append("\nDernier problème d'écoute : ").append(it) }
        }
    }

    private fun refreshContacts() {
        val granted = checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        contactsStatus.text = if (granted) "Accès aux contacts : autorisé ✓ (« appelle maman »)" else "Accès aux contacts : pas encore autorisé"
        contactsStatus.setTextColor(if (granted) Palette.NEON_GREEN else Palette.TEXT)
    }

    private fun formatAgo(seconds: Long) = when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min"
        else -> "${seconds / 3600} h"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Palette.VIOLET_DARK
        store = SettingsStore(this)
        speaker = Speaker(this)
        val s = store.load()
        val k = store.loadKeys()

        val col = Ui.column(this, 10).apply { setPadding(dp(16), dp(20), dp(16), dp(40)) }
        col.addView(Ui.text(this, "Paramètres", 22f, Palette.NEON_GREEN, bold = true))
        col.addView(Ui.text(this, "Version ${BuildConfig.VERSION_NAME}", 12f, Palette.TEXT_DIM))

        col.addView(Ui.title(this, "Assistant principal (voix, questions, vision)"))
        val providers = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        val buttons = MainProvider.entries.associateWith { p ->
            RadioButton(this).apply {
                text = p.label
                setTextColor(Palette.TEXT)
                id = p.ordinal + 1
                providers.addView(this)
            }
        }
        providers.check(buttons.getValue(s.mainProvider).id)
        col.addView(providers)
        val openAiKey = secretField("Clé API OpenAI", k.openAi)
        val openAiModel = field("Modèle OpenAI", s.openAiModel)
        val geminiKey = secretField("Clé API Gemini", k.gemini)
        val geminiModel = field("Modèle Gemini", s.geminiModel)
        val meliousKey = secretField("Clé API Melious (sk-mel-…)", k.melious)
        val meliousModel = field("Modèle Melious (texte)", s.meliousModel)
        val meliousVision = field("Modèle Melious (images)", s.meliousVisionModel)
        listOf(openAiKey, openAiModel, geminiKey, geminiModel, meliousKey, meliousModel, meliousVision).forEach { col.addView(it) }

        col.addView(Ui.title(this, "Délégation à Claude (code, analyses complexes)"))
        val anthropicKey = secretField("Clé API Anthropic", k.anthropic)
        val claudeModel = field("Modèle Claude", s.claudeModel)
        col.addView(anthropicKey)
        col.addView(claudeModel)
        val autoRoute = switch("Routage automatique vers Claude (code, débogage, analyses longues)", s.autoRouteToClaude)
        col.addView(autoRoute)

        col.addView(Ui.title(this, "Compagnon"))
        val wander = switch("Mode Promenade", s.wanderingEnabled)
        col.addView(wander)
        var delay = s.wanderDelayMinutes
        val delayLabel = Ui.text(this, "", 14f)
        fun showDelay() {
            delayLabel.text = "Part se promener après $delay min sans interaction"
        }
        showDelay()
        col.addView(delayLabel)
        col.addView(SeekBar(this).apply {
            max = 14
            progress = delay - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    delay = value + 1
                    showDelay()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })

        col.addView(Ui.title(this, "Voix et conversation"))
        val mic = switch("Micro (tap court sur la bulle)", s.micEnabled)
        val wake = switch("Dire « Bulle » pour l'activer (micro en écoute quand la bulle est affichée)", s.wakeWordEnabled)
        val tts = switch("Lecture vocale des réponses (sans fenêtre de texte quand tu parles)", s.ttsEnabled)
        val follow = switch("Rester à l'écoute après sa réponse pour continuer la discussion (dis « merci » ou ne dis rien pour finir)", s.followUpListening)
        val muteBeep = switch("Couper le bip du micro de la reconnaissance d'Android (sourdine très brève)", s.muteMicBeep)
        val locale = field("Langue (ex. fr-FR)", s.speechLocale)
        listOf(mic, wake, tts, follow, muteBeep, locale).forEach { col.addView(it) }

        col.addView(Ui.title(this, "Écoute et voix hors ligne (gratuites)"))
        col.addView(
            Ui.text(
                this,
                "Deux modèles libres, téléchargés une seule fois (automatiquement en Wi-Fi) puis utilisés sans " +
                    "Internet ni compte : l'écoute garde le micro ouvert en continu, sans couper ni biper ; la voix " +
                    "neuronale parle avec une voix naturelle.",
                13f, Palette.TEXT_DIM,
            ),
        )
        for (m in OfflineModels.ALL) {
            val status = Ui.text(this, "", 14f)
            lateinit var button: TextView
            button = Ui.button(this, "Télécharger (${m.sizeMb} Mo)") {
                ModelDownloads.start(this, m)
                refreshOffline()
            }
            col.addView(status)
            col.addView(button)
            modelRows += Triple(m, status, button)
        }
        val offline = switch("Écoute hors ligne dès que son modèle est installé (sinon : reconnaissance d'Android)", s.offlineListening)
        col.addView(offline)
        col.addView(Ui.text(this, "Sensibilité au mot « Bulle »", 13f, Palette.TEXT_DIM))
        val sensitivities = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sensitivityButtons = listOf("Basse (moins de faux réveils)", "Normale", "Haute").mapIndexed { i, label ->
            RadioButton(this).apply {
                text = label
                setTextColor(Palette.TEXT)
                id = 401 + i
                sensitivities.addView(this)
            }
        }
        sensitivities.check(sensitivityButtons[s.wakeSensitivity.coerceIn(0, 2)].id)
        col.addView(sensitivities)
        col.addView(Ui.text(this, "Reconnaissance de la question", 13f, Palette.TEXT_DIM))
        val questionEngines = RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        val questionOffline = RadioButton(this).apply {
            text = "Hors ligne (sans bip ni coupure du micro)"
            setTextColor(Palette.TEXT)
            id = 411
            questionEngines.addView(this)
        }
        val questionGoogle = RadioButton(this).apply {
            text = "Google (en ligne, très précise, avec le bip d'Android)"
            setTextColor(Palette.TEXT)
            id = 412
            questionEngines.addView(this)
        }
        questionEngines.check(if (s.questionEngine == AppSettings.QUESTION_GOOGLE) questionGoogle.id else questionOffline.id)
        col.addView(questionEngines)
        val precise = switch(
            "Avec une clé Mistral : retranscrire précisément les questions captées hors ligne (une seconde de plus, " +
                "seulement pour les questions posées à l'IA)",
            s.preciseTranscription,
        )
        col.addView(precise)
        earsDiag = Ui.text(this, "", 13f, Palette.TEXT_DIM)
        col.addView(earsDiag)

        col.addView(Ui.title(this, "Actions du téléphone"))
        col.addView(
            Ui.text(
                this,
                "Réveils, minuteurs, rappels, appels, SMS, itinéraires, musique, lampe, volume, réglages, météo, notes, " +
                    "liste de courses, agenda, photos : compris sans IA, instantanément. Pour appeler ou écrire, l'appli " +
                    "concernée s'ouvre pré-remplie et tu valides d'un geste.",
                13f, Palette.TEXT_DIM,
            ),
        )
        contactsStatus = Ui.text(this, "", 14f)
        col.addView(contactsStatus)
        col.addView(Ui.button(this, "Autoriser l'accès aux contacts") {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 30)
        })
        val weatherCity = field("Ville pour la météo (sinon : la dernière demandée)", s.weatherCity)
        col.addView(weatherCity)
        val notebook = Notebook(this)
        val carnet = Ui.text(this, "", 13f, Palette.TEXT_DIM)
        fun refreshCarnet() {
            val list = notebook.list()
            val notes = notebook.notes()
            carnet.text = "Liste de courses : " + (if (list.isEmpty()) "vide" else list.joinToString(", ")) +
                "\nNotes : " + (if (notes.isEmpty()) "aucune" else notes.takeLast(3).reversed().joinToString(" · ") { it.text } +
                    if (notes.size > 3) " (+${notes.size - 3})" else "")
        }
        refreshCarnet()
        col.addView(carnet)
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Vider la liste") {
                notebook.clearList()
                refreshCarnet()
            })
            addView(Ui.button(this@SettingsActivity, "Effacer les notes") {
                notebook.clearNotes()
                refreshCarnet()
            })
        })

        col.addView(Ui.title(this, "Demandes ratées"))
        val failureLog = FailureLog(this)
        val failuresText = Ui.text(this, "", 13f, Palette.TEXT_DIM)
        fun refreshFailures() {
            val entries = failureLog.all()
            failuresText.text = if (entries.isEmpty()) {
                "Rien pour l'instant : tout ce qu'elle n'arrive pas à faire sera listé ici."
            } else {
                entries.takeLast(10).reversed().joinToString("\n") { "• « ${it.request} » — ${it.reason}" } +
                    if (entries.size > 10) "\n(+${entries.size - 10} plus anciennes)" else ""
            }
        }
        refreshFailures()
        col.addView(failuresText)
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Envoyer en demande d'amélioration", Palette.ORANGE) {
                val entries = failureLog.all()
                if (entries.isEmpty()) {
                    Toast.makeText(this@SettingsActivity, "Aucune demande ratée à envoyer.", Toast.LENGTH_SHORT).show()
                    return@button
                }
                val draft = SelfImprove.draft(
                    FailureLog.report(entries), BuildConfig.VERSION_NAME, "Android ${Build.VERSION.RELEASE}",
                    "${Build.MANUFACTURER} ${Build.MODEL}",
                )
                val token = store.loadKeys().github
                if (token.isBlank()) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SelfImprove.newIssueUrl(draft)))) }
                    return@button
                }
                Thread {
                    val result = runCatching { SelfImprove.createIssue(token, draft) }
                    runOnUiThread {
                        result.onSuccess {
                            failureLog.clear()
                            refreshFailures()
                            Toast.makeText(this@SettingsActivity, "Demande n°${it.number} créée sur GitHub.", Toast.LENGTH_LONG).show()
                        }.onFailure {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SelfImprove.newIssueUrl(draft)))) }
                        }
                    }
                }.start()
            })
            addView(Ui.button(this@SettingsActivity, "Effacer") {
                failureLog.clear()
                refreshFailures()
            })
        })

        col.addView(Ui.title(this, "Personnalité"))
        val personalities = RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        val personalityButtons = Personality.entries.associateWith { p ->
            RadioButton(this).apply {
                text = p.label
                setTextColor(Palette.TEXT)
                id = 100 + p.ordinal
                personalities.addView(this)
            }
        }
        personalities.check(personalityButtons.getValue(s.personality).id)
        col.addView(personalities)
        val custom = field("Traits en plus (optionnel, ex. « fan de jeux vidéo, un peu taquine »)", s.personalityCustom)
        col.addView(custom)
        fun chosenPersonality() = Personality.entries.firstOrNull { personalityButtons.getValue(it).id == personalities.checkedRadioButtonId }
            ?: Personality.DEFAULT

        col.addView(Ui.title(this, "Animation et expressivité"))
        val intensities = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        val intensityButtons = Intensity.entries.associateWith { i ->
            RadioButton(this).apply {
                text = i.label
                setTextColor(Palette.TEXT)
                id = 200 + i.ordinal
                intensities.addView(this)
            }
        }
        intensities.check(intensityButtons.getValue(s.intensity).id)
        col.addView(intensities)
        val teasingEyes = switch("Réactions taquines des yeux (regard en biais, œil plissé)", s.teasingEyes)
        val discreet = switch(
            "Mode discret / concentration : mouvements réduits, pas de promenade ni de regards taquins, animation économe",
            s.discreet,
        )
        col.addView(teasingEyes)
        col.addView(discreet)
        col.addView(Ui.text(this, "À la voix aussi : « calme-toi », « mode discret », « reviens à la normale », « lâche-toi ».", 12f, Palette.TEXT_DIM))
        val showIds = switch("Afficher les numéros des animations actives sous la bulle (vérification des 50 animations)", s.showAnimationIds)
        col.addView(showIds)

        col.addView(Ui.title(this, "Voix"))
        val natural = switch("Voix naturelle (hors ligne gratuite ou IA en ligne) ; sinon voix Android", s.naturalVoice)
        col.addView(natural)
        // Moteur : hors ligne (Supertonic, gratuit), Mistral (Voxtral, voix françaises) ou Gemini.
        val engines = RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        val localRadio = RadioButton(this).apply {
            text = "Hors ligne (gratuite, sans Internet, illimitée)"
            setTextColor(Palette.TEXT)
            id = 300
            engines.addView(this)
        }
        val mistralRadio = RadioButton(this).apply { text = "Mistral (Voxtral, en ligne, clé Mistral)"; setTextColor(Palette.TEXT); id = 301; engines.addView(this) }
        val geminiRadio = RadioButton(this).apply { text = "Gemini (en ligne, clé Gemini, quota gratuit réduit)"; setTextColor(Palette.TEXT); id = 302; engines.addView(this) }
        engines.check(
            when (s.voiceEngine) {
                Speaker.Engine.GEMINI.name -> geminiRadio.id
                Speaker.Engine.MISTRAL.name -> mistralRadio.id
                else -> localRadio.id
            },
        )
        col.addView(engines)
        var localVoice = s.localVoice
        fun localVoiceText(v: Int) = "Voix hors ligne : " + LocalTts.VOICES.getOrElse(v) { "n° $v" }
        val localVoiceLabel = Ui.text(this, localVoiceText(localVoice), 14f)
        col.addView(localVoiceLabel)
        var localSpeed = s.localVoiceSpeed
        val speedLabel = Ui.text(this, "Vitesse de la voix hors ligne : $localSpeed %", 14f)
        col.addView(speedLabel)
        col.addView(SeekBar(this).apply {
            max = 70
            progress = localSpeed - 70
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    localSpeed = value + 70
                    speedLabel.text = "Vitesse de la voix hors ligne : $localSpeed %"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
        val mistralKey = secretField("Clé API Mistral (console.mistral.ai)", k.mistral)
        col.addView(mistralKey)
        var mistralVoice = s.mistralVoice
        fun mistralVoiceText(v: String) = "Voix Mistral : " + (MistralTts.VOICES[v] ?: v)
        val mistralVoiceLabel = Ui.text(this, mistralVoiceText(mistralVoice), 14f)
        col.addView(mistralVoiceLabel)
        fun chosenEngine() = when (engines.checkedRadioButtonId) {
            geminiRadio.id -> Speaker.Engine.GEMINI
            mistralRadio.id -> Speaker.Engine.MISTRAL
            else -> Speaker.Engine.LOCAL
        }
        val androidFallback = switch(
            "Si la voix en ligne ne répond pas (réseau, quota) : utiliser la voix Android au lieu d'afficher le texte",
            s.androidVoiceFallback,
        )
        col.addView(androidFallback)
        var geminiVoice = s.geminiVoice
        fun voiceText(v: String) = "Voix IA : $v" + (AppSettings.GEMINI_VOICES[v]?.let { " ($it)" } ?: "")
        val geminiVoiceLabel = Ui.text(this, voiceText(geminiVoice), 14f)
        col.addView(geminiVoiceLabel)

        // Diagnostic : volume médias, sourdine, vibreur, dernière erreur de la voix IA.
        val diag = Ui.text(this, "", 13f, Palette.TEXT_DIM)
        fun refreshDiag() {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val vol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val muted = am.isStreamMute(android.media.AudioManager.STREAM_MUSIC)
            val vibrate = am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL
            diag.text = buildString {
                append("Volume médias (sa voix) : $vol / $max")
                if (muted) append(" — COUPÉ")
                if (vol == 0 || muted) append("\n⚠ Monte le volume médias ou appuie sur « Rétablir le son ».")
                append("\nSonnerie : ").append(if (vibrate) "vibreur / silencieux" else "normale")
                append("\nDernière erreur voix IA : ").append(speaker.lastNaturalError ?: "aucune (ou pas encore testée)")
            }
        }
        refreshDiag()
        col.addView(diag)
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Rétablir le son", Palette.ORANGE) {
                fr.doubledammit.bulle.audio.BeepSilencer(this@SettingsActivity).restoreAll()
                refreshDiag()
                Toast.makeText(this@SettingsActivity, "Son rétabli (médias, notifications, système).", Toast.LENGTH_SHORT).show()
            })
            addView(Ui.button(this@SettingsActivity, "Actualiser") { refreshDiag() })
        })

        val sample = "Coucou, c'est Bulle ! Tu m'entends bien ? Dis-moi ce qui te ferait plaisir."
        fun test(androidVoice: String) {
            // Test avec ce qui est saisi à l'écran (avant même d'enregistrer).
            val voiceModel = OfflineModels.VOICE
            val localDir = ModelStore.dir(this, voiceModel).takeIf { ModelStore.isInstalled(this, voiceModel) }
            if (chosenEngine() == Speaker.Engine.LOCAL && localDir == null) {
                Toast.makeText(
                    this,
                    "La voix hors ligne n'est pas encore installée (voir « Écoute et voix hors ligne ») : autre voix utilisée.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            speaker.natural = Speaker.chooseNatural(
                s.copy(
                    naturalVoice = natural.isChecked, voiceEngine = chosenEngine().name, geminiVoice = geminiVoice,
                    mistralVoice = mistralVoice, localVoice = localVoice, localVoiceSpeed = localSpeed,
                ),
                ApiKeys(gemini = geminiKey.input.text.toString().trim(), mistral = cleanApiKey(mistralKey.input.text.toString())),
                localDir,
            )
            speaker.naturalOnly = !androidFallback.isChecked
            speaker.onDone = {
                refreshDiag()
                speaker.lastNaturalError?.let {
                    val then = if (androidFallback.isChecked) "voix Android utilisée" else "rien n'a été dit"
                    Toast.makeText(this, "Voix IA indisponible après 3 essais ($then) : $it", Toast.LENGTH_LONG).show()
                }
            }
            speaker.speak(
                sample, locale.input.text.toString().ifBlank { "fr-FR" }, androidVoice,
                voiceStyle(chosenPersonality(), Expression.HAPPY), Expression.HAPPY,
            )
        }

        // Voix Android : secours hors ligne ou sans clé Gemini.
        var voiceName = s.voiceName
        val voiceLabel = Ui.text(this, "Voix Android (secours) : automatique", 14f)

        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Voix hors ligne") {
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Voix hors ligne")
                    .setItems(LocalTts.VOICES.toTypedArray()) { _, which ->
                        localVoice = which
                        localVoiceLabel.text = localVoiceText(localVoice)
                        engines.check(localRadio.id)
                        test(voiceName)
                    }
                    .show()
            })
        })
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Voix Mistral") {
                val ids = MistralTts.VOICES.keys.toList()
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Voix Mistral")
                    .setItems(ids.map { MistralTts.VOICES.getValue(it) }.toTypedArray()) { _, which ->
                        mistralVoice = ids[which]
                        mistralVoiceLabel.text = mistralVoiceText(mistralVoice)
                        engines.check(mistralRadio.id)
                        test(voiceName)
                    }
                    .show()
            })
            addView(Ui.button(this@SettingsActivity, "Voix Gemini") {
                val names = AppSettings.GEMINI_VOICES.keys.toList()
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Voix IA")
                    .setItems(names.map { voiceText(it).removePrefix("Voix IA : ") }.toTypedArray()) { _, which ->
                        geminiVoice = names[which]
                        geminiVoiceLabel.text = voiceText(geminiVoice)
                        engines.check(geminiRadio.id)
                        test(voiceName)
                    }
                    .show()
            })
            addView(Ui.button(this@SettingsActivity, "Tester", Palette.LIME) { test(voiceName) })
        })

        col.addView(voiceLabel)
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Changer de voix Android") {
                val voices = speaker.voices(locale.input.text.toString().ifBlank { "fr-FR" })
                if (voices.isEmpty()) {
                    Toast.makeText(this@SettingsActivity, "Aucune voix trouvée : installe les voix françaises de « Services vocaux Google ».", Toast.LENGTH_LONG).show()
                    return@button
                }
                val names = listOf("Automatique (la plus naturelle)") + voices.map { v ->
                    val q = if (v.quality >= android.speech.tts.Voice.QUALITY_HIGH) "★ " else ""
                    q + v.name + if (v.isNetworkConnectionRequired) " (en ligne)" else ""
                }
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Voix Android")
                    .setItems(names.toTypedArray()) { _, which ->
                        voiceName = if (which == 0) "" else voices[which - 1].name
                        voiceLabel.text = "Voix Android (secours) : " + names[which]
                        speaker.natural = null
                        speaker.speak(sample, locale.input.text.toString().ifBlank { "fr-FR" }, voiceName)
                    }
                    .show()
            })
        })
        if (voiceName.isNotBlank()) voiceLabel.text = "Voix Android (secours) : $voiceName"

        col.addView(Ui.title(this, "Auto-amélioration (GitHub)"))
        col.addView(
            Ui.text(
                this,
                "Dis « Améliore-toi : <ton idée> ». Bulle crée une demande (Issue) sur le dépôt ${Updater.REPOSITORY} ; " +
                    "GitHub la prépare sur une branche à part, vérifie la compilation et ouvre une Pull Request en " +
                    "brouillon. Rien n'arrive sur ton téléphone sans que tu fusionnes toi-même. Sans jeton, la page " +
                    "GitHub s'ouvre pré-remplie.",
                13f, Palette.TEXT_DIM,
            ),
        )
        val githubToken = secretField("Jeton GitHub (optionnel : accès « Issues » de ce dépôt seulement)", k.github)
        col.addView(githubToken)

        col.addView(Ui.title(this, "Écran verrouillé"))
        val lockWake = switch(
            "Dire « Bulle » téléphone verrouillé : l'écran s'allume et elle apparaît en grand pour répondre " +
                "(le téléphone reste verrouillé ; n'importe qui à côté peut aussi lui parler)",
            s.lockScreenWake,
        )
        col.addView(lockWake)
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            if (!nm.canUseFullScreenIntent()) {
                col.addView(
                    Ui.text(
                        this,
                        "Sur certains téléphones, Android exige l'autorisation « Notifications plein écran » pour " +
                            "qu'elle apparaisse sur l'écran verrouillé.",
                        13f, Palette.TEXT_DIM,
                    ),
                )
                col.addView(Ui.button(this, "Autoriser les notifications plein écran") {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
                })
            }
        }

        col.addView(Ui.title(this, "Capture d'écran"))
        val keepShare = switch(
            "Garder le partage d'écran ouvert : Android ne demande l'accord qu'une fois tant que la bulle tourne " +
                "(icône de partage visible dans la barre d'état)",
            s.keepScreenShare,
        )
        col.addView(keepShare)
        col.addView(
            Ui.text(
                this,
                if (ScreenshotService.isAvailable) "Capture sans confirmation : activée ✓"
                else "Pour ne plus jamais voir la fenêtre « Partager votre écran » : active « Bulle de Pixel – capture " +
                    "d'écran » dans Accessibilité > Applis installées. Si c'est grisé : Infos de l'appli > ⋮ > " +
                    "Autoriser les paramètres restreints, puis réessaie. Le service sert seulement aux captures que tu demandes.",
                13f, if (ScreenshotService.isAvailable) Palette.NEON_GREEN else Palette.TEXT_DIM,
            ),
        )
        col.addView(Ui.row(this).apply {
            addView(Ui.button(this@SettingsActivity, "Ouvrir Accessibilité") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(Ui.button(this@SettingsActivity, "Infos de l'appli") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            })
        })

        col.addView(
            Ui.text(
                this,
                "Les clés sont chiffrées sur ce téléphone (Android Keystore) et ne sont envoyées qu'au fournisseur concerné.",
                12f, Palette.TEXT_DIM,
            ),
        )

        col.addView(Ui.filledButton(this, "Enregistrer") {
            fun EditText.value(def: String) = text.toString().trim().ifEmpty { def }
            val provider = MainProvider.entries.first { buttons.getValue(it).id == providers.checkedRadioButtonId }
            store.save(
                AppSettings(
                    mainProvider = provider,
                    openAiModel = openAiModel.input.value(AppSettings.DEFAULT_OPENAI_MODEL),
                    geminiModel = geminiModel.input.value(AppSettings.DEFAULT_GEMINI_MODEL),
                    claudeModel = claudeModel.input.value(AppSettings.DEFAULT_CLAUDE_MODEL),
                    meliousModel = meliousModel.input.value(AppSettings.DEFAULT_MELIOUS_MODEL),
                    meliousVisionModel = meliousVision.input.value(AppSettings.DEFAULT_MELIOUS_VISION_MODEL),
                    autoRouteToClaude = autoRoute.isChecked,
                    wanderingEnabled = wander.isChecked,
                    wanderDelayMinutes = delay,
                    micEnabled = mic.isChecked,
                    ttsEnabled = tts.isChecked,
                    speechLocale = locale.input.value("fr-FR"),
                    voiceName = voiceName,
                    wakeWordEnabled = wake.isChecked,
                    followUpListening = follow.isChecked,
                    naturalVoice = natural.isChecked,
                    geminiVoice = geminiVoice,
                    voiceEngine = chosenEngine().name,
                    mistralVoice = mistralVoice,
                    personality = chosenPersonality(),
                    personalityCustom = custom.input.text.toString().trim(),
                    keepScreenShare = keepShare.isChecked,
                    lockScreenWake = lockWake.isChecked,
                    muteMicBeep = muteBeep.isChecked,
                    intensity = Intensity.entries.firstOrNull { intensityButtons.getValue(it).id == intensities.checkedRadioButtonId }
                        ?: Intensity.STANDARD,
                    teasingEyes = teasingEyes.isChecked,
                    discreet = discreet.isChecked,
                    showAnimationIds = showIds.isChecked,
                    androidVoiceFallback = androidFallback.isChecked,
                    offlineListening = offline.isChecked,
                    wakeSensitivity = (sensitivities.checkedRadioButtonId - 401).coerceIn(0, 2),
                    questionEngine = if (questionEngines.checkedRadioButtonId == questionGoogle.id) {
                        AppSettings.QUESTION_GOOGLE
                    } else {
                        AppSettings.QUESTION_OFFLINE
                    },
                    preciseTranscription = precise.isChecked,
                    localVoice = localVoice,
                    localVoiceSpeed = localSpeed,
                    weatherCity = weatherCity.input.text.toString().trim(),
                ),
            )
            store.saveKeys(
                ApiKeys(
                    openAiKey.input.value(""), geminiKey.input.value(""), anthropicKey.input.value(""), meliousKey.input.value(""),
                    githubToken.input.value(""), mistralKey.input.value(""),
                ),
            )
            OverlayService.reload(this)
            Toast.makeText(this, "Paramètres enregistrés.", Toast.LENGTH_SHORT).show()
            finish()
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            addView(col)
        })
    }

    /** Champ libellé + saisie. */
    private inner class Field(label: String, value: String, secret: Boolean) : LinearLayout(this@SettingsActivity) {
        val input = EditText(this@SettingsActivity).apply {
            setText(value)
            setTextColor(Palette.TEXT)
            setSingleLine(true)
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        }

        init {
            orientation = VERTICAL
            addView(Ui.text(this@SettingsActivity, label, 13f, Palette.TEXT_DIM))
            if (secret) {
                val row = Ui.row(this@SettingsActivity)
                row.addView(input, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                var shown = false
                lateinit var toggle: TextView
                toggle = Ui.button(this@SettingsActivity, "Afficher", Palette.TEXT) {
                    shown = !shown
                    input.inputType = InputType.TYPE_CLASS_TEXT or
                        if (shown) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                    input.setSelection(input.text.length)
                    toggle.text = if (shown) "Masquer" else "Afficher"
                }
                row.addView(toggle)
                addView(row)
            } else {
                addView(input)
            }
        }
    }

    private fun field(label: String, value: String) = Field(label, value, secret = false)
    private fun secretField(label: String, value: String) = Field(label, value, secret = true)

    @Suppress("DEPRECATION")
    private fun switch(label: String, checked: Boolean): CompoundButton = Switch(this).apply {
        text = label
        setTextColor(Palette.TEXT)
        isChecked = checked
    }
}
