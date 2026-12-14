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
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.audio.VoiceInput
import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.core.SettingsStore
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

        /** Lance l'appli nommée ; renvoie son nom affiché, ou null si introuvable. */
        fun onLaunchApp(name: String): String?
    }

    private val store = SettingsStore(context)
    private val voice = VoiceInput(context)
    private val speaker = Speaker(context)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val history = ArrayList<ChatTurn>()
    private var requestId = 0
    private var lastImage: ImageData? = null
    private var lastImagePath: String? = null

    var settings = AppSettings()
        private set
    var keys = ApiKeys()
        private set
    var reply: Reply? = null
        private set
    var busy = false
        private set
    val isListening get() = voice.isListening

    fun reload() {
        settings = store.load()
        keys = store.loadKeys()
    }

    fun setWandering(enabled: Boolean) {
        settings = settings.copy(wanderingEnabled = enabled)
        store.save(settings)
    }

    /** Tap court : démarre ou arrête l'écoute. */
    fun toggleVoice() {
        if (voice.isListening) {
            voice.stop()
            ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
            return
        }
        if (busy) return
        speaker.stop()
        reload()
        if (!settings.micEnabled) {
            localMessage("Micro désactivé dans les paramètres. Utilise la saisie texte (appui long).", isError = false)
            return
        }
        setReply(null)
        ui.onMode(BubbleMode.LISTENING, heavy = false, error = false)
        voice.start(settings.speechLocale, object : VoiceInput.Listener {
            override fun onLevel(level: Double) = ui.onAudioLevel(level)
            override fun onPartial(text: String) = ui.onTranscript(text)
            override fun onFinal(text: String) {
                if (text.isBlank()) ui.onMode(BubbleMode.IDLE, heavy = false, error = false) else submit(text)
            }
            override fun onError(message: String) = localMessage(message, isError = true)
        })
    }

    /** Phrase tapée ou dictée. `forceClaude` = bouton « Envoyer à Claude ». */
    fun submit(text: String, forceClaude: Boolean = false) {
        val q = text.trim()
        if (q.isEmpty()) return
        if (!forceClaude && execute(CommandParser.parse(q), q)) return
        ask(q, image = null, imagePath = null, forceClaude = forceClaude)
    }

    /** Exécute un ordre local ; false si c'est une question pour l'IA. */
    private fun execute(cmd: Command, question: String): Boolean {
        reload()
        when (cmd) {
            is Command.SetPosture -> {
                ui.onPosture(cmd.posture)
                ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                confirm(cmd.confirmation)
            }
            is Command.CaptureScreen -> ui.onCaptureRequested(question)
            is Command.PickImage -> ui.onPickRequested(question)
            is Command.LaunchApp -> {
                val label = ui.onLaunchApp(cmd.appName) ?: return false
                ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
                confirm("J'ouvre $label.")
            }
            is Command.Ask -> return false
        }
        return true
    }

    private fun confirm(text: String) {
        if (settings.ttsEnabled) speaker.speak(text, settings.speechLocale)
    }

    /** Analyse d'une capture d'écran ou d'une image importée (JPEG). */
    fun analyzeImage(file: File, question: String) {
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null) {
            localMessage("Image illisible.", isError = true)
            return
        }
        val image = ImageData(Base64.encodeToString(bytes, Base64.NO_WRAP))
        ask(question.ifBlank { "Analyse cette image." }, image, file.absolutePath, forceClaude = false)
    }

    private fun ask(question: String, image: ImageData?, imagePath: String?, forceClaude: Boolean) {
        if (voice.isListening) voice.stop()
        speaker.stop()
        reload()
        val decision = AiRouter.decide(question, settings, keys, forceClaude, hasImage = image != null)
        val target = decision.target
        if (target == null) {
            localMessage(decision.problem.orEmpty(), isError = true, question = question)
            return
        }
        val id = ++requestId
        busy = true
        lastImage = image
        lastImagePath = imagePath
        setReply(null)
        ui.onTranscript(question)
        ui.onMode(BubbleMode.THINKING, heavy = target == AiTarget.CLAUDE, error = false)
        if (image != null) ui.onScan(true)

        val client = AiRouter.client(target, settings, keys, hasImage = image != null)
        val system = when {
            image != null -> Prompts.VISION
            target == AiTarget.CLAUDE -> Prompts.CLAUDE
            else -> Prompts.MAIN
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
                ui.onScan(false)
                result.onSuccess { answer ->
                    // L'IA a reconnu un ordre (ouvrir une appli, posture…) : on l'exécute.
                    val action = if (image == null && target == AiTarget.MAIN) MessageParser.action(answer) else null
                    if (action != null) {
                        val cmd = CommandParser.parse(action)
                        if (cmd !is Command.Ask) {
                            if (execute(cmd, question)) {
                                setReply(null)
                                val said = MessageParser.withoutSearchLine(answer)
                                if (said.isNotBlank()) confirm(said)
                            } else if (cmd is Command.LaunchApp) {
                                localMessage("Je ne trouve pas l'appli « ${cmd.appName} » sur ce téléphone.", isError = false, question = question)
                            }
                            return@post
                        }
                    }
                    history += ChatTurn(Role.USER, question)
                    history += ChatTurn(Role.ASSISTANT, MessageParser.withoutSearchLine(answer))
                    while (history.size > MAX_HISTORY) history.removeAt(0)
                    setReply(Reply(answer, question, client.label, imagePath = imagePath))
                    ui.onMode(BubbleMode.SPEAKING, heavy = false, error = false)
                    if (currentSettings.ttsEnabled) speaker.speak(MessageParser.speakable(answer), currentSettings.speechLocale)
                }.onFailure { e ->
                    setReply(Reply("${client.label} : ${e.message}", question, client.label, isError = true, imagePath = imagePath))
                    ui.onMode(BubbleMode.SPEAKING, heavy = false, error = true)
                }
            }
        }
    }

    /** Renvoie la dernière question (et sa dernière image) à Claude. */
    fun sendLastToClaude() {
        val q = reply?.question?.takeIf { it.isNotBlank() } ?: return
        ask(q, lastImage, lastImagePath, forceClaude = true)
    }

    fun readAloud() {
        val r = reply ?: return
        speaker.speak(MessageParser.speakable(r.text), settings.speechLocale)
    }

    /** Ferme la réponse, annule la requête en cours et revient au repos. */
    fun dismiss() {
        requestId++
        busy = false
        if (voice.isListening) voice.stop()
        speaker.stop()
        ui.onScan(false)
        setReply(null)
        ui.onMode(BubbleMode.IDLE, heavy = false, error = false)
    }

    fun destroy() {
        voice.stop()
        speaker.shutdown()
        worker.shutdownNow()
    }

    private fun setReply(r: Reply?) {
        reply = r
        ui.onReply(r)
    }

    private fun localMessage(text: String, isError: Boolean, question: String = "") {
        busy = false
        setReply(Reply(text, question, "Bulle", isError = isError))
        ui.onMode(BubbleMode.SPEAKING, heavy = false, error = isError)
    }

    private companion object {
        const val MAX_HISTORY = 20
    }
}
