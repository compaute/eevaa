package fr.doubledammit.bulle.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import fr.doubledammit.bulle.command.WakeWord
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * Écoute continue hors ligne (Vosk) : un seul flux micro reste ouvert tant que la bulle écoute.
 * Fini les relances de la reconnaissance d'Android toutes les quelques secondes, avec leurs bips
 * et leurs coupures.
 *  - Veille : seuls les passages de voix (voir [VoiceGate]) passent par une grammaire réduite
 *    (« Bulle » et des mots proches) ; « Bulle » assez sûr → la suite de la phrase est transcrite
 *    en dictée libre.
 *  - Question : dictée libre de la prochaine phrase (après « Bulle » seul, un tap ou une réponse).
 *  - Pause : le micro reste ouvert mais le son est ignoré (pendant qu'elle parle, qu'elle réfléchit).
 * Les rappels arrivent sur le thread principal.
 */
class OfflineListener(context: Context) {
    interface Listener {
        /** Niveau de voix 0..1 (animations), environ 10 fois par seconde. */
        fun onLevel(level: Double)

        /**
         * « Bulle » reconnu. `command` = ce qui suit dans la même phrase (vide si rien : l'écoute de la
         * question est alors déjà lancée), `audio` = le son de cette suite.
         */
        fun onWake(command: String, audio: ShortArray)

        /** Texte provisoire de la phrase en cours (mode question). */
        fun onPartial(text: String)

        /** Phrase complète en mode question : texte de Vosk et son (pour une transcription plus précise). */
        fun onUtterance(text: String, audio: ShortArray)

        /** Mode question : rien n'a été dit dans le délai (retour à la veille). */
        fun onQuestionTimeout()

        /** Micro ou modèle inutilisable : l'appelant repasse à la reconnaissance d'Android. */
        fun onFailure(message: String)
    }

    enum class Mode { WAKE, QUESTION, PAUSED }

    private class Request(val mode: Mode, val timeoutMs: Long)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var thread: Thread? = null

    @Volatile
    private var wanted = false

    @Volatile
    private var listener: Listener? = null
    private val request = AtomicReference<Request?>(null)

    @Volatile
    var minConfidence = WakeWord.minConfidence(1)

    /** Le flux micro tourne (modèle chargé, enregistrement en cours). */
    @Volatile
    var isRunning = false
        private set

    // État de la phrase en cours : thread d'écoute seulement.
    private val gate = VoiceGate()
    private var mode = Mode.PAUSED
    private var questionDeadline = 0L
    private var ignoreUntil = 0L
    private var levelTick = 0
    private val segment = ArrayList<ShortArray>()
    private var wakeRec: Recognizer? = null
    private var fullRec: Recognizer? = null
    private var wakeEnd: Double? = null
    private var probableWake = false
    private val fullText = StringBuilder()
    private var lastPartial = ""

    @Volatile
    private var modelDir: File? = null

    /** Démarre (ou garde) le flux micro avec ce modèle, dans le mode demandé. */
    fun start(modelDir: File, listener: Listener, mode: Mode, timeoutMs: Long = QUESTION_TIMEOUT_MS) {
        this.listener = listener
        this.modelDir = modelDir
        request.set(Request(mode, timeoutMs))
        synchronized(lock) {
            wanted = true
            // Un fil existe déjà (en marche ou en train de fermer le micro) : il verra la demande.
            if (thread != null) return
            thread = Thread({ run() }, "bulle-oreilles").apply {
                isDaemon = true
                start()
            }
        }
    }

    /** Change de mode sans toucher au micro (sans effet si le flux est arrêté). */
    fun listen(mode: Mode, timeoutMs: Long = QUESTION_TIMEOUT_MS) {
        request.set(Request(mode, timeoutMs))
    }

    /** Coupe le micro (l'appli passe en arrière-plan, une autre reconnaissance prend la main…). */
    fun stop() {
        synchronized(lock) { wanted = false }
    }

    private fun post(block: Listener.() -> Unit) {
        val l = listener ?: return
        main.post { if (listener === l) l.block() }
    }

    /** Fil d'écoute : rouvre le micro si on le redemande pendant qu'il se fermait. */
    private fun run() {
        while (true) {
            val failure = session()
            synchronized(lock) {
                if (failure != null) wanted = false
                if (!wanted) {
                    thread = null
                    if (failure != null) {
                        lastError = failure
                        post { onFailure(failure) }
                    }
                    return
                }
            }
        }
    }

    /** Une période de micro ouvert ; renvoie un message d'erreur, ou null après un arrêt normal. */
    private fun session(): String? {
        val dir = modelDir ?: return "Modèle d'écoute hors ligne absent."
        val model = try {
            VoskModels.obtain(dir)
        } catch (e: Throwable) {
            return "Modèle d'écoute hors ligne illisible (${e.message ?: e.javaClass.simpleName})."
        }
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "Autorise le micro pour que Bulle t'entende."
        }
        // La reconnaissance d'Android peut garder le micro un court instant : quelques essais avant d'abandonner.
        var record = openRecord()
        var attempt = 0
        while (record == null && wanted && attempt++ < OPEN_ATTEMPTS) {
            Thread.sleep(OPEN_RETRY_MS)
            record = openRecord()
        }
        if (record == null) return if (wanted) "Micro indisponible (utilisé par une autre appli ?)." else null
        try {
            record.startRecording()
            isRunning = true
            lastError = null
            mode = Mode.PAUSED
            val buf = ShortArray(VoiceGate.FRAME_SAMPLES)
            while (wanted) {
                val n = record.read(buf, 0, buf.size)
                if (n < 0) return "Le micro s'est interrompu (erreur $n)."
                if (n == 0) continue
                onFrame(if (n == buf.size) buf.copyOf() else buf.copyOf(n), model)
            }
            return null
        } catch (e: Throwable) {
            return "Écoute hors ligne interrompue (${e.message ?: e.javaClass.simpleName})."
        } finally {
            isRunning = false
            runCatching { record.stop() }
            record.release()
            closeRecognizers()
            resetSegment()
            mode = Mode.PAUSED
        }
    }

    @Suppress("MissingPermission")
    private fun openRecord(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(VoiceGate.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // 4 s de marge : la transcription d'une phrase peut occuper le thread un moment.
        val size = maxOf(min, VoiceGate.SAMPLE_RATE * 2 * 4)
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val r = runCatching {
                AudioRecord(source, VoiceGate.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            }.getOrNull() ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) return r
            r.release()
        }
        return null
    }

    // ------------------------------------------------------------ Trames

    private fun onFrame(frame: ShortArray, model: Model) {
        request.getAndSet(null)?.let { applyRequest(it) }
        if (mode == Mode.PAUSED) return
        val now = SystemClock.elapsedRealtime()
        if (now < ignoreUntil) return
        val step = gate.push(frame)
        if (++levelTick % 2 == 0) {
            val level = gate.voiceLevel
            post { onLevel(level) }
        }
        if (step.started) beginSegment(model)
        for (f in step.feed) feed(f, model)
        if (step.ended) endSegment(model)
        if (mode == Mode.QUESTION && !gate.isOpen && now > questionDeadline) {
            mode = Mode.WAKE
            resetSegment()
            post { onQuestionTimeout() }
        }
    }

    private fun applyRequest(r: Request) {
        val now = SystemClock.elapsedRealtime()
        if (r.mode == mode && gate.isOpen) {
            // Même mode pendant qu'on parle : on ne coupe pas la phrase, on prolonge seulement le délai.
            if (mode == Mode.QUESTION) questionDeadline = now + r.timeoutMs
            return
        }
        val wasPaused = mode == Mode.PAUSED
        mode = r.mode
        resetSegment()
        if (mode == Mode.QUESTION) questionDeadline = now + r.timeoutMs
        // Fin de sa propre voix : la queue du son encore dans la pièce n'est pas prise pour une phrase.
        if (wasPaused && mode != Mode.PAUSED) ignoreUntil = now + ECHO_GUARD_MS
    }

    private fun resetSegment() {
        gate.close()
        closeRecognizers()
        segment.clear()
        fullText.setLength(0)
        wakeEnd = null
        probableWake = false
        lastPartial = ""
    }

    private fun closeRecognizers() {
        wakeRec?.let { runCatching { it.close() } }
        fullRec?.let { runCatching { it.close() } }
        wakeRec = null
        fullRec = null
    }

    private fun newFull(model: Model) = Recognizer(model, VoiceGate.SAMPLE_RATE.toFloat()).apply { setWords(true) }

    private fun beginSegment(model: Model) {
        closeRecognizers()
        segment.clear()
        fullText.setLength(0)
        wakeEnd = null
        probableWake = false
        lastPartial = ""
        if (mode == Mode.QUESTION) {
            gate.hangoverMs = QUESTION_HANGOVER_MS
            fullRec = newFull(model)
        } else {
            gate.hangoverMs = WAKE_HANGOVER_MS
            // Nouvelle grammaire à chaque phrase : les instants des mots partent du début de la phrase.
            wakeRec = Recognizer(model, VoiceGate.SAMPLE_RATE.toFloat(), WakeWord.VOSK_GRAMMAR).apply { setWords(true) }
        }
    }

    private fun feed(f: ShortArray, model: Model) {
        segment.add(f)
        val wake = wakeRec
        if (mode == Mode.WAKE && wakeEnd == null && wake != null) {
            if (wake.acceptWaveForm(f, f.size)) {
                checkWake(wake.result)
            } else if (!probableWake && WakeWord.inPartial(Heard.parse(wake.partialResult).text)) {
                // Probablement « Bulle » : on laisse plus de temps pour finir la phrase.
                probableWake = true
                gate.hangoverMs = QUESTION_HANGOVER_MS
            }
            if (wakeEnd != null) followAfterWake(model)
            return
        }
        val full = fullRec ?: return
        if (full.acceptWaveForm(f, f.size)) {
            append(Heard.parse(full.result).text)
        } else if (mode == Mode.QUESTION) {
            val partial = join(fullText.toString(), Heard.parse(full.partialResult).text)
            if (partial != lastPartial) {
                lastPartial = partial
                post { onPartial(partial) }
            }
        }
    }

    private fun checkWake(json: String) {
        val heard = Heard.parse(json)
        val w = WakeWord.inGrammarResult(heard, minConfidence) ?: return
        wakeEnd = w.end
        lastWakeConfidence = w.conf
    }

    /** « Bulle » reconnu en cours de phrase : la dictée libre reprend le son depuis la fin du mot. */
    private fun followAfterWake(model: Model) {
        val end = wakeEnd ?: return
        wakeRec?.let { runCatching { it.close() } }
        wakeRec = null
        gate.hangoverMs = QUESTION_HANGOVER_MS
        val full = newFull(model)
        fullRec = full
        val rest = Pcm.from(Pcm.concat(segment), end, VoiceGate.SAMPLE_RATE)
        if (rest.isNotEmpty() && full.acceptWaveForm(rest, rest.size)) append(Heard.parse(full.result).text)
    }

    private fun endSegment(model: Model) {
        when (mode) {
            Mode.WAKE -> {
                if (wakeEnd == null) wakeRec?.let { checkWake(it.finalResult) }
                if (wakeEnd != null && fullRec == null) followAfterWake(model)
                val end = wakeEnd
                if (end == null) {
                    closeRecognizers()
                    return
                }
                fullRec?.let { append(Heard.parse(it.finalResult).text) }
                closeRecognizers()
                val audio = Pcm.from(Pcm.concat(segment), end, VoiceGate.SAMPLE_RATE)
                val command = WakeWord.stripLeading(fullText.toString())
                remember("bulle $command".trim())
                if (command.isBlank()) {
                    // « Bulle » seul : la question suit, l'écoute en dictée libre commence tout de suite.
                    mode = Mode.QUESTION
                    questionDeadline = SystemClock.elapsedRealtime() + QUESTION_TIMEOUT_MS
                } else {
                    mode = Mode.PAUSED
                }
                segment.clear()
                post { onWake(command, audio) }
            }
            Mode.QUESTION -> {
                fullRec?.let { append(Heard.parse(it.finalResult).text) }
                closeRecognizers()
                val text = WakeWord.stripLeading(fullText.toString())
                fullText.setLength(0)
                // Bruit, souffle ou fin de sa propre voix transcrits en « euh », « ah » : ce n'est pas une phrase.
                if (text.isBlank() || isFiller(text)) {
                    segment.clear()
                    return
                }
                val audio = Pcm.concat(segment)
                segment.clear()
                remember(text)
                mode = Mode.PAUSED
                post { onUtterance(text, audio) }
            }
            Mode.PAUSED -> Unit
        }
    }

    private fun isFiller(text: String): Boolean {
        val words = text.split(' ').filter { it.isNotBlank() }
        return words.all { it in FILLERS } || (words.size == 1 && words[0].length <= 2 && words[0] !in SHORT_ANSWERS)
    }

    private fun append(text: String) {
        if (text.isBlank()) return
        if (fullText.isNotEmpty()) fullText.append(' ')
        fullText.append(text)
    }

    private fun join(a: String, b: String) = listOf(a, b).filter { it.isNotBlank() }.joinToString(" ")

    private fun remember(text: String) {
        lastHeard = text
        lastHeardAt = System.currentTimeMillis()
    }

    companion object {
        const val QUESTION_TIMEOUT_MS = 8_000L
        const val FOLLOW_UP_TIMEOUT_MS = 7_000L
        private const val WAKE_HANGOVER_MS = 800
        private const val QUESTION_HANGOVER_MS = 1_000
        private const val ECHO_GUARD_MS = 400L
        private const val OPEN_ATTEMPTS = 6
        private const val OPEN_RETRY_MS = 300L
        private val FILLERS = setOf("euh", "heu", "hein", "ah", "oh", "bah", "ben", "hum", "hm", "mm", "mmh", "pff", "le", "la", "les", "de", "et")
        private val SHORT_ANSWERS = setOf("ok", "si", "un", "go")

        /** Diagnostic (paramètres) : dernière phrase comprise, quand, et confiance du dernier « Bulle ». */
        @Volatile
        var lastHeard: String = ""
            private set

        @Volatile
        var lastHeardAt: Long = 0L
            private set

        @Volatile
        var lastWakeConfidence: Double = 0.0
            private set

        @Volatile
        var lastError: String? = null
            private set
    }
}

/** Modèle Vosk chargé une seule fois par processus (lourd en mémoire, partagé par les écoutes). */
private object VoskModels {
    private var path: String? = null
    private var model: Model? = null

    @Synchronized
    fun obtain(dir: File): Model {
        val p = dir.absolutePath
        model?.let { if (path == p) return it }
        val m = Model(p)
        model = m
        path = p
        return m
    }
}
