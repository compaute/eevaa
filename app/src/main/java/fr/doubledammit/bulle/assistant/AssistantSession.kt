package fr.doubledammit.bulle.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.AiRouter
import fr.doubledammit.bulle.ai.AiTarget
import fr.doubledammit.bulle.ai.ChatTurn
import fr.doubledammit.bulle.ai.ImageData
import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.ai.Prompts
import fr.doubledammit.bulle.ai.Role
import fr.doubledammit.bulle.ai.Segment
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.audio.VoiceInput
import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.command.WakeWord
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.core.SettingsStore
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Zone
import fr.doubledammit.bulle.ai.ToneDetector
import fr.doubledammit.bulle.core.personaText
import fr.doubledammit.bulle.core.voiceStyle
import fr.doubledammit.bulle.command.FollowUp
import fr.doubledammit.bulle.improve.SelfImprove
import fr.doubledammit.bulle.BuildConfig
import android.os.Build
import fr.doubledammit.bulle.core.Intensity
import fr.doubledammit.bulle.core.Liveliness
import fr.doubledammit.bulle.audio.MistralStt
import fr.doubledammit.bulle.audio.ModelDownloads
import fr.doubledammit.bulle.audio.ModelStore
import fr.doubledammit.bulle.audio.OfflineListener
import fr.doubledammit.bulle.audio.OfflineModel
import fr.doubledammit.bulle.audio.OfflineModels
import fr.doubledammit.bulle.audio.Pcm
import fr.doubledammit.bulle.audio.VoiceGate
import android.os.SystemClock
import fr.doubledammit.bulle.command.PhoneAction
import fr.doubledammit.bulle.core.FailureLog
import fr.doubledammit.bulle.system.PhoneActions
import fr.doubledammit.bulle.system.Weather
import java.io.File
import java.util.concurrent.Executors

/** Réponse affichée dans la fenêtre de dialogue. */
data class Reply(
    val text: String,
    val question: String,
    val source: String,
    val isError: Boolean = false,
    val imagePath: String? = null,
) {
    val fromClaude get() = source == "Claude"
    val display get() = MessageParser.withoutSearchLine(text)
    val searchQuery get() = MessageParser.searchQuery(text)
}

/**
 * Orchestre un échange : écoute → commande locale (posture, capture, image)
 * ou réflexion (assistant principal / Claude, avec vision) → réponse.
 */
class AssistantSession(context: Context, private val ui: Ui) {
    interface Ui {
        fun onMode(mode: BubbleMode, heavy: Boolean, error: Boolean)
        fun onAudioLevel(level: Double)
        fun onTranscript(text: String)
        fun onReply(reply: Reply?)
        fun onPosture(posture: Posture)
        fun onCaptureRequested(question: String)
        fun onPickRequested(question: String)
        fun onScan(active: Boolean)

        /** Ton de la réponse : expression de la masse (curieux, enthousiaste, concentré, perplexe). */
        fun onExpression(expression: Expression)

        /**
         * Fin de l'analyse d'image : zone d'intérêt estimée (fractions 0..1 de la capture) sur laquelle
         * les gouttelettes s'agglutinent, ou null (image importée, zone inconnue) : convergence vers la masse.
         */
        fun onFocusZone(zone: Zone?)

        /** Analyse d'image ou capture en échec : onde d'alerte rouge, puis fin de l'effet. */
        fun onScanFailed()

        /** Lance l'appli nommée ; renvoie son nom affiché, ou null si introuvable. */
        fun onLaunchApp(name: String): String?

        /** Niveau de voix entendu pendant l'écoute passive du mot « Bulle » (repli sur le bord). */
        fun onAmbientLevel(level: Double)

        /** On l'a appelée puis on n'a rien dit (petit frisson d'impatience). */
        fun onIgnored()

        /** Réglages d'expressivité changés (paramètres, menu rapide ou commande vocale). */
        fun onLiveliness(liveliness: Liveliness)

        /** Ouvre une page web (demande d'amélioration GitHub pré-remplie). */
        fun onOpenUrl(url: String)
    }

    private val app = context.applicationContext
    private val store = SettingsStore(context)
    private val voice = VoiceInput(context)

    /** Écoute continue hors ligne (Vosk) : un seul flux micro, sans relances ni bips. */
    private val ears = OfflineListener(context)

    /** Mode demandé à l'écoute hors ligne (thread principal). */
    private var earsMode = OfflineListener.Mode.PAUSED

    /** La question attendue par l'écoute hors ligne suit une réponse (relance de conversation). */
    private var earsFollowUp = false

    /** Écoute hors ligne en échec (micro, modèle) : reconnaissance d'Android jusqu'au prochain essai. */
    private var earsBrokenUntil = 0L

    /** Dernière erreur de l'écoute hors ligne (diagnostic des paramètres). */
    var earsError: String? = null
        private set

    /** Transcription Mistral refusée (clé, droits) : plus d'essai pendant un moment. */
    private var sttRefusedUntil = 0L

    /** Actions du téléphone (réveil, appel, musique…) et journal de ce qui a raté. */
    private val phone = PhoneActions(context)
    private val failures = FailureLog(context)

    /**
     * Précision attendue après une question de Bulle (« À quelle heure ? ») : la réponse sera lue
     * précédée de ce début de phrase (« réveille-moi à » + « sept heures »).
     */
    private var pendingPrefix: String? = null
    private var pendingAt = 0L
    private val speaker = Speaker(context)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val history = ArrayList<ChatTurn>()
    private var requestId = 0
    private var lastImage: ImageData? = null
    private var lastImagePath: String? = null

    /** Écoute passive du mot « Bulle » en cours. */
    private var wakeListening = false
    private var wakeEnabledByHost = false
    private var wakeHeard = false
    private val restartWake = Runnable { startWakeWord() }

    var settings = AppSettings()
        private set
    var keys = ApiKeys()
        private set

    /** Réponse affichée dans la fenêtre (null si aucune). */
    var reply: Reply? = null
        private set

    /** Dernière réponse, même lue à voix haute sans fenêtre (menu « Dernière réponse »). */
    var lastReply: Reply? = null
        private set
    var busy = false
        private set
    val isListening get() = (voice.isListening && !wakeListening) || earsMode == OfflineListener.Mode.QUESTION

    /** Ton de la réponse en cours de lecture : base des expressions phrase par phrase. */
    private var replyTone = Expression.NEUTRAL

    /** La réponse en cours vient d'une question à la voix : écouter la suite après l'avoir dite. */
    private var followUp = false

    init {
        // Jamais de sourdine du bip pendant qu'elle parle ou prépare sa voix ; son rendu avant chaque lecture.
        voice.silencer.blocked = { speaker.isBusy }
        speaker.beforePlayback = { voice.silencer.unmuteNow() }
        // Les yeux jouent avec le texte : chaque phrase dite peut changer l'expression.
        speaker.onSegment = { sentence ->
            ui.onExpression(ToneDetector.forSentence(sentence, replyTone))
        }
        // Voix IA interrompue en cours de réponse malgré les réessais : la suite s'affiche en texte.
        speaker.onNaturalFailed = {
            if (reply == null) lastReply?.let { setReply(it) }
        }
        // Modèles hors ligne manquants : téléchargés seuls en Wi-Fi (écoute puis voix).
        ModelDownloads.autoStart(context)
        speaker.onDone = {
            when {
                busy || voice.isListening -> Unit
                // Conversation : le micro reste ouvert pour enchaîner sans redire « Bulle ».
                followUp -> {
                    followUp = false
                    listenFollowUp()
                }
                // Fin de la lecture d'une réponse sans fenêtre : retour au repos.
                reply == null -> {
                    ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                    scheduleWake()
                }
            }
        }
    }

    fun reload() {
        settings = store.load()
        keys = store.loadKeys()
        // Voix naturelle : hors ligne (modèle installé) par défaut, ou Mistral / Gemini ; sinon voix Android.
        val voiceModel = ModelStore.dir(app, OfflineModels.VOICE).takeIf { ModelStore.isInstalled(app, OfflineModels.VOICE) }
        speaker.natural = Speaker.chooseNatural(settings, keys, voiceModel)
        speaker.naturalOnly = !settings.androidVoiceFallback
        voice.silencer.enabled = settings.muteMicBeep
    }

    private val persona get() = personaText(settings.personality, settings.personalityCustom)

    private fun say(text: String, expression: Expression = Expression.NEUTRAL) {
        replyTone = expression
        // Elle parle : l'écoute hors ligne ignore le son (sa propre voix) sans couper le micro.
        earsPause()
        // Le son coupé pour le bip du micro est rendu avant qu'elle parle.
        voice.silencer.unmuteNow()
        speaker.speak(text, settings.speechLocale, settings.voiceName, voiceStyle(settings.personality, expression), expression)
    }

    fun setWandering(enabled: Boolean) {
        settings = settings.copy(wanderingEnabled = enabled)
        store.save(settings)
    }

    /** Applique et enregistre des réglages d'expressivité (null = inchangé). */
    fun setLiveliness(intensity: Intensity? = null, discreet: Boolean? = null, teasing: Boolean? = null) {
        settings = settings.copy(
            intensity = intensity ?: settings.intensity,
            discreet = discreet ?: settings.discreet,
            teasingEyes = teasing ?: settings.teasingEyes,
        )
        store.save(settings)
        ui.onLiveliness(settings.liveliness)
    }

    // ------------------------------------------------------ Mot « Bulle »

    /** L'hôte (bulle flottante ou appli au premier plan) autorise l'écoute du mot « Bulle ». */
    fun setWakeWordActive(active: Boolean) {
        wakeEnabledByHost = active
        if (active) {
            // Seul l'hôte actif (page ou bulle flottante) annonce les modèles qui viennent d'arriver.
            ModelDownloads.onInstalled = announceModel
            startWakeWord()
        } else {
            if (ModelDownloads.onInstalled === announceModel) ModelDownloads.onInstalled = null
            stopWakeWord()
            earsOff()
        }
    }

    private val announceModel: (OfflineModel) -> Unit = { m -> onModelReady(m) }

    /** Modèle hors ligne installé : la nouvelle écoute prend le relais, la nouvelle voix se présente. */
    private fun onModelReady(m: OfflineModel) {
        reload()
        if (m.id == OfflineModels.LISTEN.id) {
            if (!busy && !speaker.isSpeaking) scheduleWake(300)
            return
        }
        if (busy || speaker.isSpeaking || reply != null || !settings.ttsEnabled || speaker.natural?.engine != Speaker.Engine.LOCAL) return
        ui.onExpression(Expression.HAPPY)
        ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
        say("Ma nouvelle voix est prête : elle marche sans Internet, et c'est gratuit !", Expression.HAPPY)
    }

    /** Diagnostic voix (paramètres) : sourdine en cours, dernière erreur de la voix IA. */
    val voiceDiagnostic
        get() = "Écoute : ${earsStatus()}\n" +
            "Sourdine du bip en cours : ${if (voice.silencer.isMuting) "oui" else "non"}\n" +
            "Voix : ${voiceLabel(speaker.natural?.engine)}\n" +
            "Dernière erreur de la voix naturelle : ${speaker.lastNaturalError ?: "aucune"}"

    private fun voiceLabel(engine: Speaker.Engine?) = when (engine) {
        Speaker.Engine.LOCAL -> "hors ligne (Supertonic, gratuite)"
        Speaker.Engine.MISTRAL -> "Mistral (en ligne)"
        Speaker.Engine.GEMINI -> "Gemini (en ligne)"
        null -> "voix Android (voix naturelle désactivée, modèle hors ligne pas encore installé et aucune clé)"
    }

    /** Rend le son de tout ce que Bulle a pu couper (bouton du diagnostic). */
    fun restoreSound() = voice.silencer.restoreAll()

    // Relance de l'écoute passive : assez espacée pour limiter les bips des services qui en jouent un.
    private fun scheduleWake(delayMs: Long = 700) {
        main.removeCallbacks(restartWake)
        main.postDelayed(restartWake, delayMs)
    }

    private fun stopWakeWord() {
        main.removeCallbacks(restartWake)
        if (wakeListening && voice.isListening) voice.stop()
        wakeListening = false
        if (earsMode == OfflineListener.Mode.WAKE) earsPause()
    }

    private fun startWakeWord() {
        reload()
        if (!wakeEnabledByHost || !settings.wakeWordEnabled || !settings.micEnabled) {
            // Plus d'écoute passive : le micro est vraiment rendu.
            earsOff()
            return
        }
        if (busy || reply != null || voice.isListening || speaker.isSpeaking) return
        if (offlineEars()) {
            wakeListening = true
            earsOn(OfflineListener.Mode.WAKE)
            return
        }
        // Reconnaissance d'Android pour la veille : l'écoute hors ligne doit d'abord rendre le micro.
        earsOff()
        wakeListening = true
        wakeHeard = false
        voice.start(settings.speechLocale, object : VoiceInput.Listener {
            override fun onLevel(level: Double) {
                if (wakeHeard) ui.onAudioLevel(level) else ui.onAmbientLevel(level)
            }

            override fun onPartial(text: String) {
                // Le mot est entendu : la bulle réagit tout de suite et écoute la suite.
                if (!wakeHeard && WakeWord.find(text) != null) {
                    wakeHeard = true
                    speaker.stop()
                    ui.onMode(BubbleMode.LISTENING, heavy = false, error = false)
                }
                if (wakeHeard) ui.onTranscript(WakeWord.after(text).orEmpty())
            }

            override fun onFinal(text: String) {
                wakeListening = false
                val rest = WakeWord.after(text)
                when {
                    rest == null -> {
                        if (wakeHeard) ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                        scheduleWake()
                    }
                    rest.isBlank() -> listen()
                    else -> submit(rest, fromVoice = true)
                }
            }

            override fun onError(message: String) {
                wakeListening = false
                if (wakeHeard) ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                // Pause plus longue après une erreur pour ne pas boucler.
                scheduleWake(3000)
            }
        })
    }

    // ------------------------------------------------ Écoute hors ligne (Vosk)

    /** Écoute hors ligne utilisable : réglage actif, modèle installé, pas d'échec récent. */
    private fun offlineEars(): Boolean =
        settings.offlineListening && SystemClock.elapsedRealtime() >= earsBrokenUntil &&
            ModelStore.isInstalled(app, OfflineModels.LISTEN)

    /** La question elle-même est captée hors ligne (sinon : reconnaissance d'Android, en ligne). */
    private fun offlineQuestions(): Boolean = offlineEars() && settings.questionEngine != AppSettings.QUESTION_GOOGLE

    private fun earsOn(mode: OfflineListener.Mode, timeoutMs: Long = OfflineListener.QUESTION_TIMEOUT_MS) {
        earsMode = mode
        ears.minConfidence = WakeWord.minConfidence(settings.wakeSensitivity)
        ears.start(ModelStore.dir(app, OfflineModels.LISTEN), earsListener, mode, timeoutMs)
    }

    /** Le micro reste ouvert mais le son est ignoré (elle parle, elle réfléchit). */
    private fun earsPause() {
        if (earsMode == OfflineListener.Mode.PAUSED) return
        earsMode = OfflineListener.Mode.PAUSED
        ears.listen(OfflineListener.Mode.PAUSED)
    }

    /** Micro rendu (appli en arrière-plan, reconnaissance d'Android, écoute désactivée). */
    private fun earsOff() {
        earsMode = OfflineListener.Mode.PAUSED
        ears.stop()
    }

    private fun earsStatus(): String = when {
        !settings.offlineListening -> "reconnaissance d'Android (écoute hors ligne désactivée)"
        !ModelStore.isInstalled(app, OfflineModels.LISTEN) -> "reconnaissance d'Android (modèle hors ligne pas encore installé)"
        SystemClock.elapsedRealtime() < earsBrokenUntil -> "reconnaissance d'Android (écoute hors ligne en échec : ${earsError.orEmpty()})"
        ears.isRunning -> "hors ligne, micro ouvert en continu ✓"
        else -> "hors ligne (en attente)"
    }

    private val earsListener = object : OfflineListener.Listener {
        override fun onLevel(level: Double) {
            if (earsMode == OfflineListener.Mode.QUESTION) ui.onAudioLevel(level) else ui.onAmbientLevel(level)
        }

        override fun onWake(command: String, audio: ShortArray) {
            wakeListening = false
            followUp = false
            speaker.stop()
            // Réaction immédiate (et grande bulle sur l'écran verrouillé), même si l'ordre suit dans la phrase.
            ui.onMode(BubbleMode.LISTENING, heavy = false, error = false)
            if (command.isNotBlank()) {
                earsMode = OfflineListener.Mode.PAUSED
                heard(command, audio)
                return
            }
            setReply(null)
            ui.onTranscript("")
            if (settings.questionEngine == AppSettings.QUESTION_GOOGLE) {
                listenWithAndroid()
                return
            }
            // L'écoute de la question a déjà commencé côté micro : rien n'est perdu.
            earsMode = OfflineListener.Mode.QUESTION
            earsFollowUp = false
        }

        override fun onPartial(text: String) = ui.onTranscript(text)

        override fun onUtterance(text: String, audio: ShortArray) {
            earsMode = OfflineListener.Mode.PAUSED
            if (earsFollowUp && FollowUp.isEnding(text)) {
                earsFollowUp = false
                ui.onExpression(Expression.HAPPY)
                ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                say("Avec plaisir !", Expression.HAPPY)
                return
            }
            earsFollowUp = false
            heard(text, audio)
        }

        override fun onQuestionTimeout() {
            earsMode = OfflineListener.Mode.WAKE
            wakeListening = true
            if (!earsFollowUp) ui.onIgnored()
            earsFollowUp = false
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            // Veille seulement si elle est voulue (sinon le micro est rendu).
            scheduleWake(300)
        }

        override fun onFailure(message: String) {
            earsError = message
            earsBrokenUntil = SystemClock.elapsedRealtime() + EARS_RETRY_MS
            earsMode = OfflineListener.Mode.PAUSED
            wakeListening = false
            if (!busy && !speaker.isSpeaking) ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            // Repli : reconnaissance d'Android en attendant.
            scheduleWake(1500)
        }
    }

    /**
     * Phrase entendue hors ligne. Un ordre du téléphone part tout de suite ; une vraie question peut
     * d'abord être retranscrite plus précisément par Mistral (si une clé est enregistrée).
     */
    private fun heard(text: String, audio: ShortArray) {
        if (pendingPrefix != null || CommandParser.parse(text) !is Command.Ask || !canRefine(audio)) {
            submit(text, fromVoice = true)
            return
        }
        val key = keys.mistral
        val id = ++requestId
        busy = true
        ui.onTranscript(text)
        ui.onMode(BubbleMode.THINKING, heavy = false, error = false)
        worker.execute {
            val better = runCatching { MistralStt(key).transcribe(Pcm.wav(audio, VoiceGate.SAMPLE_RATE)) }
            main.post {
                if (id != requestId) return@post
                busy = false
                val status = (better.exceptionOrNull() as? AiException)?.status
                if (status == 401 || status == 403) sttRefusedUntil = SystemClock.elapsedRealtime() + STT_PAUSE_MS
                val refined = better.getOrNull()?.let { WakeWord.stripLeading(it) }?.takeIf { it.isNotBlank() }
                submit(refined ?: text, fromVoice = true)
            }
        }
    }

    private fun canRefine(audio: ShortArray): Boolean =
        settings.preciseTranscription && keys.mistral.isNotBlank() &&
            SystemClock.elapsedRealtime() >= sttRefusedUntil && audio.size >= VoiceGate.SAMPLE_RATE / 3

    // ------------------------------------------------------------ Écoute

    /**
     * Écoute de relance juste après une réponse dite à voix haute. Silence, « merci »,
     * « c'est tout »… : retour discret au repos (pas de message d'erreur).
     */
    private fun listenFollowUp() {
        stopWakeWord()
        reload()
        if (!settings.micEnabled) {
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            scheduleWake()
            return
        }
        ui.onMode(BubbleMode.LISTENING, heavy = false, error = false)
        if (offlineQuestions()) {
            earsFollowUp = true
            earsOn(OfflineListener.Mode.QUESTION, OfflineListener.FOLLOW_UP_TIMEOUT_MS)
            return
        }
        earsOff()
        voice.start(settings.speechLocale, object : VoiceInput.Listener {
            override fun onLevel(level: Double) = ui.onAudioLevel(level)
            override fun onPartial(text: String) = ui.onTranscript(text)
            override fun onFinal(text: String) {
                val said = (WakeWord.after(text) ?: text).trim()
                when {
                    said.isBlank() -> endConversation()
                    FollowUp.isEnding(said) -> {
                        ui.onExpression(Expression.HAPPY)
                        ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                        say("Avec plaisir !", Expression.HAPPY)
                    }
                    else -> submit(said, fromVoice = true)
                }
            }

            override fun onError(message: String) = endConversation()
        })
    }

    private fun endConversation() {
        ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
        scheduleWake(800)
    }

    /** Tap court : démarre ou arrête l'écoute (ou coupe la voix si elle parle). */
    fun toggleVoice() {
        followUp = false
        if (speaker.isSpeaking) {
            speaker.stop()
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            scheduleWake()
            return
        }
        if (earsMode == OfflineListener.Mode.QUESTION) {
            earsPause()
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            scheduleWake()
            return
        }
        if (voice.isListening && !wakeListening) {
            voice.stop()
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            scheduleWake()
            return
        }
        if (busy) return
        listen()
    }

    private fun listen() {
        stopWakeWord()
        reload()
        if (!settings.micEnabled) {
            localMessage("Micro désactivé dans les paramètres. Utilise la saisie texte (appui long).", isError = false)
            return
        }
        setReply(null)
        ui.onMode(BubbleMode.LISTENING, heavy = false, error = false)
        if (offlineQuestions()) {
            earsFollowUp = false
            earsOn(OfflineListener.Mode.QUESTION)
            return
        }
        listenWithAndroid()
    }

    /** Question captée par la reconnaissance d'Android (en ligne) : l'écoute hors ligne rend le micro. */
    private fun listenWithAndroid() {
        earsOff()
        voice.start(settings.speechLocale, object : VoiceInput.Listener {
            override fun onLevel(level: Double) = ui.onAudioLevel(level)
            override fun onPartial(text: String) = ui.onTranscript(text)
            override fun onFinal(text: String) {
                if (text.isBlank()) {
                    ui.onIgnored()
                    ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                    scheduleWake()
                } else {
                    submit(text, fromVoice = true)
                }
            }
            override fun onError(message: String) = localMessage(message, isError = true)
        })
    }

    /** Phrase tapée ou dictée. `forceClaude` = bouton « Envoyer à Claude ». */
    fun submit(text: String, forceClaude: Boolean = false, fromVoice: Boolean = false) {
        var q = text.trim()
        if (q.isEmpty()) return
        val prefix = pendingPrefix?.takeIf { SystemClock.elapsedRealtime() - pendingAt < PENDING_MS }
        pendingPrefix = null
        if (prefix != null && !forceClaude) {
            if (FollowUp.isEnding(q) || CommandParser.normalize(q) in CANCEL_WORDS) {
                ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                confirm("D'accord, j'annule.")
                return
            }
            q = prefix + q
        }
        stopWakeWord()
        if (!forceClaude && execute(CommandParser.parse(q), q, fromVoice)) {
            scheduleWake(1500)
            return
        }
        ask(q, image = null, imagePath = null, forceClaude = forceClaude, fromVoice = fromVoice)
    }

    /** Exécute un ordre local ; false si c'est une question pour l'IA. */
    /** La capture / l'image demandée l'a été à la voix : sa réponse sera dite, sans fenêtre de texte. */
    private var visualFromVoice = false

    private fun execute(cmd: Command, question: String, fromVoice: Boolean = false): Boolean {
        reload()
        when (cmd) {
            is Command.SetPosture -> {
                ui.onPosture(cmd.posture)
                ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                confirm(cmd.confirmation)
            }
            is Command.CaptureScreen -> {
                visualFromVoice = fromVoice
                ui.onCaptureRequested(question)
            }
            is Command.PickImage -> {
                visualFromVoice = fromVoice
                ui.onPickRequested(question)
            }
            is Command.LaunchApp -> {
                val label = ui.onLaunchApp(cmd.appName) ?: return false
                ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                confirm("J'ouvre $label.")
            }
            is Command.Improve -> requestImprovement(cmd.request)
            is Command.SetLiveliness -> {
                setLiveliness(cmd.intensity, cmd.discreet, cmd.teasing)
                ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                confirm(cmd.confirmation)
            }
            is Command.Phone -> runPhone(cmd.action, question)
            is Command.Ask -> return false
        }
        return true
    }

    // ------------------------------------------------ Actions du téléphone

    private fun runPhone(a: PhoneAction, question: String) {
        when (a) {
            is PhoneAction.NeedMore -> askMore(a.prefix, a.question)
            is PhoneAction.Weather -> weather(a, question)
            else -> {
                val outcome = phone.perform(a)
                if (!outcome.ok) failures.add(question, outcome.problem ?: "action impossible")
                tell(outcome.say, outcome.ok, question)
            }
        }
    }

    /** Il manque une précision : Bulle la demande puis écoute la réponse (même sans relance automatique). */
    private fun askMore(prefix: String, ask: String) {
        pendingPrefix = prefix
        pendingAt = SystemClock.elapsedRealtime()
        ui.onExpression(Expression.CURIOUS)
        if (settings.ttsEnabled) {
            followUp = settings.micEnabled
            ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
            say(ask, Expression.CURIOUS)
        } else {
            setReply(Reply(ask, "", "Bulle"))
            if (settings.micEnabled) listenFollowUp()
        }
    }

    /** Résultat d'une action : dit à voix haute (ou affiché si la lecture vocale est coupée). */
    private fun tell(text: String, ok: Boolean, question: String) {
        val expression = if (ok) Expression.HAPPY else Expression.UNSURE
        ui.onExpression(expression)
        when {
            text.isBlank() -> ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            settings.ttsEnabled -> {
                ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                say(text, expression)
            }
            else -> {
                lastReply = Reply(text, question, "Bulle", isError = !ok)
                setReply(lastReply)
                ui.onMode(BubbleMode.SPEAKING, heavy = false, error = !ok)
            }
        }
    }

    /** Météo Open-Meteo (réseau) : ville dite, sinon celle retenue ; la ville dite devient la ville par défaut. */
    private fun weather(a: PhoneAction.Weather, question: String) {
        val city = a.city ?: settings.weatherCity.ifBlank { null }
        if (city == null) {
            askMore("météo ${if (a.dayOffset == 1) "demain " else ""}à ", "Pour quelle ville ?")
            return
        }
        val id = ++requestId
        busy = true
        ui.onExpression(Expression.FOCUSED)
        ui.onMode(BubbleMode.THINKING, heavy = false, error = false)
        if (settings.ttsEnabled) speaker.warmUp()
        worker.execute {
            val result = runCatching { Weather.report(city, a.dayOffset, a.rainFocus) }
            main.post {
                if (id != requestId) return@post
                busy = false
                result.onSuccess { (text, place) ->
                    if (a.city != null && place.name != settings.weatherCity) {
                        settings = settings.copy(weatherCity = place.name)
                        store.save(settings)
                    }
                    lastReply = Reply(text, question, "Météo")
                    tell(text, true, question)
                }.onFailure { e ->
                    failures.add(question, "météo : ${e.message}")
                    tell(e.message ?: "La météo ne répond pas.", false, question)
                }
            }
        }
    }

    /**
     * « Améliore-toi : … » → Issue GitHub `self-improve` (jamais de code modifié ici).
     * Avec jeton : créée directement ; sans jeton ou en cas d'échec : page pré-remplie à valider.
     */
    private fun requestImprovement(request: String) {
        if (request.length < 4) {
            ui.onExpression(Expression.CURIOUS)
            ui.onMode(if (settings.ttsEnabled) BubbleMode.SPEAKING else BubbleMode.IDLE, heavy = false, error = false)
            confirm("Dis-moi ce que tu veux améliorer, par exemple : améliore-toi, ajoute un mode nuit.")
            return
        }
        val draft = SelfImprove.draft(
            request, BuildConfig.VERSION_NAME, "Android ${Build.VERSION.RELEASE}", "${Build.MANUFACTURER} ${Build.MODEL}",
        )
        val token = keys.github
        if (token.isBlank()) {
            ui.onOpenUrl(SelfImprove.newIssueUrl(draft))
            ui.onExpression(Expression.HAPPY)
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            confirm("Je t'ouvre GitHub avec la demande pré-remplie : il te reste à la valider.")
            return
        }
        busy = true
        ui.onExpression(Expression.FOCUSED)
        ui.onMode(BubbleMode.THINKING, heavy = false, error = false)
        worker.execute {
            val result = runCatching { SelfImprove.createIssue(token, draft) }
            main.post {
                busy = false
                result.onSuccess { created ->
                    lastReply = Reply("Demande d'amélioration n°${created.number} créée : ${created.url}", request, "GitHub")
                    ui.onExpression(Expression.HAPPY)
                    ui.onMode(if (settings.ttsEnabled) BubbleMode.SPEAKING else BubbleMode.IDLE, heavy = false, error = false)
                    confirm(
                        "C'est noté ! Demande numéro ${created.number} envoyée sur GitHub. Elle sera préparée sur une " +
                            "branche à part, et rien n'arrive ici sans ta validation.",
                    )
                    scheduleWake(4000)
                }.onFailure { e ->
                    // Jeton refusé, réseau… : repli sur la page pré-remplie.
                    ui.onOpenUrl(SelfImprove.newIssueUrl(draft))
                    ui.onExpression(Expression.UNSURE)
                    ui.onMode(if (settings.ttsEnabled) BubbleMode.SPEAKING else BubbleMode.IDLE, heavy = false, error = false)
                    confirm("GitHub a refusé la création directe (${e.message}). Je t'ouvre la page pour la valider à la main.")
                    scheduleWake(4000)
                }
            }
        }
    }

    private fun confirm(text: String) {
        if (settings.ttsEnabled) say(text)
    }

    /** Analyse d'une capture d'écran ou d'une image importée (JPEG). */
    fun analyzeImage(file: File, question: String, fromScreen: Boolean = false) {
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null) {
            localMessage("Image illisible.", isError = true)
            return
        }
        val image = ImageData(Base64.encodeToString(bytes, Base64.NO_WRAP))
        val spoken = visualFromVoice
        visualFromVoice = false
        ask(question.ifBlank { "Analyse cette image." }, image, file.absolutePath, forceClaude = false, fromVoice = spoken, fromScreen = fromScreen)
    }

    private fun ask(
        question: String,
        image: ImageData?,
        imagePath: String?,
        forceClaude: Boolean,
        fromVoice: Boolean,
        fromScreen: Boolean = false,
    ) {
        stopWakeWord()
        if (voice.isListening) voice.stop()
        earsPause()
        speaker.stop()
        reload()
        val decision = AiRouter.decide(question, settings, keys, forceClaude, hasImage = image != null)
        val target = decision.target
        if (target == null) {
            localMessage(decision.problem.orEmpty(), isError = true, question = question)
            return
        }
        val id = ++requestId
        followUp = false
        busy = true
        lastImage = image
        lastImagePath = imagePath
        setReply(null)
        ui.onTranscript(question)
        ui.onExpression(Expression.NEUTRAL)
        ui.onMode(BubbleMode.THINKING, heavy = target == AiTarget.CLAUDE, error = false)
        if (image != null) ui.onScan(true)

        val client = AiRouter.client(target, settings, keys, hasImage = image != null)
        // La voix hors ligne se charge pendant que l'IA réfléchit.
        if (settings.ttsEnabled) speaker.warmUp()
        val system = when {
            image != null -> {
                val vision = Prompts.withPersona(if (fromScreen) Prompts.VISION_SCREEN else Prompts.VISION, persona)
                if (fromVoice && settings.ttsEnabled) vision + "\n" + Prompts.SPOKEN_VISION else vision
            }
            target == AiTarget.CLAUDE -> Prompts.withPersona(Prompts.CLAUDE, persona)
            else -> Prompts.forMain(persona, spoken = fromVoice && settings.ttsEnabled)
        }
        val turns = history + ChatTurn(Role.USER, question, image)
        val currentSettings = settings
        worker.execute {
            val result = try {
                Result.success(client.complete(system, turns))
            } catch (e: AiException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(AiException("Erreur inattendue : ${e.message}"))
            }
            main.post {
                if (id != requestId) return@post
                busy = false
                result.onSuccess { answer ->
                    // Analyse terminée : les gouttelettes s'agglutinent sur la zone vue (estimée par l'IA), puis reviennent.
                    if (image != null) ui.onFocusZone(if (fromScreen) MessageParser.zone(answer) else null)
                    // L'IA a reconnu un ordre (ouvrir une appli, posture…) : on l'exécute.
                    val action = if (image == null && target == AiTarget.MAIN) MessageParser.action(answer) else null
                    if (action != null) {
                        val cmd = CommandParser.parse(action)
                        if (cmd is Command.Phone) {
                            // L'action dit elle-même son résultat (ou pose sa question) : pas la phrase de l'IA.
                            setReply(null)
                            execute(cmd, question, fromVoice)
                            scheduleWake(1500)
                            return@post
                        }
                        if (cmd !is Command.Ask) {
                            if (execute(cmd, question, fromVoice)) {
                                setReply(null)
                                val said = MessageParser.withoutSearchLine(answer)
                                if (said.isNotBlank()) confirm(said)
                                scheduleWake(1500)
                            } else if (cmd is Command.LaunchApp) {
                                failures.add(question, "appli introuvable : ${cmd.appName}")
                                localMessage("Je ne trouve pas l'appli « ${cmd.appName} » sur ce téléphone.", isError = false, question = question)
                            }
                            return@post
                        }
                    }
                    // Elle répond qu'elle ne peut pas : noté dans les demandes ratées (paramètres).
                    if (image == null && FailureLog.looksLikeRefusal(answer)) failures.add(question, "l'IA a répondu ne pas pouvoir le faire")
                    history += ChatTurn(Role.USER, question)
                    history += ChatTurn(Role.ASSISTANT, MessageParser.withoutSearchLine(answer))
                    while (history.size > MAX_HISTORY) history.removeAt(0)
                    val r = Reply(answer, question, client.label, imagePath = imagePath)
                    lastReply = r
                    // Question à la voix + lecture vocale : la bulle répond sans fenêtre de texte (y compris
                    // pour une capture d'écran), sauf s'il y a du code. Texte et boutons restent dans « Dernière réponse ».
                    val voiceOnly = fromVoice && currentSettings.ttsEnabled &&
                        MessageParser.parse(r.display).none { it is Segment.Code }
                    if (!voiceOnly) setReply(r)
                    val tone = ToneDetector.forReply(answer, question)
                    replyTone = tone
                    ui.onExpression(tone)
                    ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                    if (currentSettings.ttsEnabled) {
                        followUp = fromVoice && currentSettings.followUpListening && currentSettings.micEnabled
                        say(MessageParser.speakable(answer), tone)
                    } else if (voiceOnly) {
                        ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                    }
                }.onFailure { e ->
                    if (image != null) ui.onScanFailed() else ui.onScan(false)
                    ui.onExpression(Expression.UNSURE)
                    setReply(Reply("${client.label} : ${e.message}", question, client.label, isError = true, imagePath = imagePath))
                    ui.onMode(BubbleMode.SPEAKING, heavy = false, error = true)
                }
            }
        }
    }

    /** Renvoie la dernière question (et sa dernière image) à Claude. */
    fun sendLastToClaude() {
        val q = (reply ?: lastReply)?.question?.takeIf { it.isNotBlank() } ?: return
        ask(q, lastImage, lastImagePath, forceClaude = true, fromVoice = false)
    }

    fun readAloud() {
        val r = reply ?: lastReply ?: return
        say(MessageParser.speakable(r.text), ToneDetector.detect(r.display))
    }

    /** Réaffiche la dernière réponse (même si elle a été seulement lue à voix haute). */
    fun showLastReply() {
        lastReply?.let { setReply(it) }
    }

    /** Ferme la réponse, annule la requête en cours et revient au repos. */
    fun dismiss() {
        requestId++
        busy = false
        followUp = false
        if (voice.isListening) voice.stop()
        earsPause()
        speaker.stop()
        ui.onScan(false)
        setReply(null)
        ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
        scheduleWake()
    }

    fun destroy() {
        main.removeCallbacks(restartWake)
        earsOff()
        voice.destroy()
        speaker.shutdown()
        worker.shutdownNow()
    }

    private fun setReply(r: Reply?) {
        reply = r
        ui.onReply(r)
    }

    private fun localMessage(text: String, isError: Boolean, question: String = "") {
        busy = false
        setReply(Reply(text, question, "Bulle", isError = isError).also { lastReply = it })
        ui.onExpression(ToneDetector.detect(text, isError))
        ui.onMode(BubbleMode.SPEAKING, heavy = false, error = isError)
    }

    private companion object {
        const val MAX_HISTORY = 20

        /** Après un échec de l'écoute hors ligne : nouvel essai au bout d'une minute. */
        const val EARS_RETRY_MS = 60_000L

        /** Clé Mistral refusée pour la transcription : on n'insiste pas pendant 30 minutes. */
        const val STT_PAUSE_MS = 30 * 60_000L

        /** Une précision demandée (« À quelle heure ? ») est attendue pendant 40 secondes. */
        const val PENDING_MS = 40_000L

        /** Réponses qui annulent la demande en attente (phrase entière seulement). */
        val CANCEL_WORDS = setOf("annule", "annuler", "oublie", "oublie ca", "laisse tomber", "laisse")
    }
}
