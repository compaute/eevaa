package fr.doubledammit.bulle.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Reconnaissance vocale. Un seul SpeechRecognizer est gardé et réutilisé :
 * le recréer à chaque écoute provoque des déconnexions du service (erreur 11).
 * La reconnaissance sur l'appareil (plus rapide) est préférée quand elle existe.
 * À utiliser sur le thread principal.
 */
class VoiceInput(private val context: Context) {
    interface Listener {
        fun onLevel(level: Double)
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var onDeviceFailed = false
    private var retries = 0
    private var lastCancel = 0L
    private var locale = "fr-FR"
    private var listener: Listener? = null

    var isListening = false
        private set

    private fun obtain(): SpeechRecognizer {
        recognizer?.let { return it }
        val useOnDevice = !onDeviceFailed && Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        onDevice = useOnDevice
        val r = if (useOnDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(callbacks)
        recognizer = r
        return r
    }

    private fun reset() {
        recognizer?.destroy()
        recognizer = null
    }

    fun start(locale: String, listener: Listener) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("Reconnaissance vocale indisponible sur ce téléphone.")
            return
        }
        this.locale = locale
        this.listener = listener
        retries = 0
        isListening = true
        // Relancer juste après une annulation fait échouer le service (erreur 5) : petite pause.
        val wait = 450 - (android.os.SystemClock.uptimeMillis() - lastCancel)
        if (wait > 0) main.postDelayed({ if (isListening) begin() }, wait) else begin()
    }

    private fun begin() {
        isListening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Fin de phrase détectée plus vite (moins d'attente après la dernière parole).
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }
        obtain().startListening(intent)
    }

    /** Arrête l'écoute sans renvoyer de résultat (aucun rappel tardif vers le prochain écouteur). */
    fun stop() {
        if (isListening) {
            recognizer?.cancel()
            lastCancel = android.os.SystemClock.uptimeMillis()
        }
        isListening = false
        main.removeCallbacksAndMessages(null)
    }

    fun destroy() {
        isListening = false
        reset()
    }

    private val callbacks = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit

        // Android renvoie un niveau RMS d'environ -2 à 10 dB : ramené à 0..1.
        override fun onRmsChanged(rmsdB: Float) {
            listener?.onLevel(((rmsdB + 2) / 12.0).coerceIn(0.0, 1.0))
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { listener?.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            listener?.onFinal(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
        }

        override fun onError(error: Int) {
            isListening = false
            when {
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> listener?.onFinal("")
                // Reconnaissance sur l'appareil indisponible ou instable : on repasse à celle de Google.
                onDevice && (error == ERROR_LANGUAGE_NOT_SUPPORTED || error == ERROR_LANGUAGE_UNAVAILABLE || error in RETRYABLE) -> {
                    onDeviceFailed = true
                    reset()
                    main.postDelayed({ begin() }, 150)
                }
                // Service déconnecté / client / occupé : on recrée le recognizer et on réessaie une fois.
                retries < 2 && error in RETRYABLE -> {
                    retries++
                    reset()
                    isListening = true
                    main.postDelayed({ begin() }, 500L * retries)
                }
                else -> {
                    reset()
                    listener?.onError(describe(error))
                }
            }
        }
    }

    private fun describe(error: Int) = when (error) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Reconnaissance vocale : réseau indisponible."
        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Micro inaccessible : autorise-le dans l'application."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Le micro est déjà utilisé par une autre appli."
        SpeechRecognizer.ERROR_CLIENT, ERROR_SERVER_DISCONNECTED, 10 -> "Je n'ai pas réussi à t'écouter. Touche-moi pour réessayer."
        else -> "Erreur de reconnaissance vocale ($error)."
    }

    private companion object {
        // Codes ajoutés dans les versions récentes d'Android (valeurs stables).
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
        val RETRYABLE = setOf(SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, ERROR_SERVER_DISCONNECTED, 10)
    }
}

/**
 * Synthèse vocale. Utilise le moteur Google (voix naturelles) quand il est
 * installé, et choisit la meilleure voix française disponible (ou celle
 * choisie dans les paramètres).
 */
class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var pending: Triple<String, String, String>? = null
    private var lastUtterance = ""

    /** Appelé quand la lecture complète est terminée (thread principal). */
    var onDone: (() -> Unit)? = null

    private val tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext, { status -> onInit(status) }, GOOGLE_TTS)
    }

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == lastUtterance) main.post { onDone?.invoke() }
                }

                @Deprecated("Remplacé par onError(String, Int)")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == lastUtterance) main.post { onDone?.invoke() }
                }
            })
        }
        pending?.let { (text, locale, voice) -> speak(text, locale, voice) }
        pending = null
    }

    val isSpeaking get() = ready && tts.isSpeaking

    /** Voix disponibles pour une langue, la meilleure en premier. */
    fun voices(locale: String): List<Voice> {
        if (!ready) return emptyList()
        val lang = Locale.forLanguageTag(locale).language
        return runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == lang && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(
                compareByDescending<Voice> { it.quality }
                    .thenByDescending { it.isNetworkConnectionRequired }
                    .thenBy { it.name },
            )
    }

    fun speak(text: String, locale: String, voiceName: String = "") {
        if (text.isBlank()) return
        if (!ready) {
            pending = Triple(text, locale, voiceName)
            return
        }
        val voice = voices(locale).let { list -> list.firstOrNull { it.name == voiceName } ?: list.firstOrNull() }
        if (voice != null) tts.voice = voice else tts.language = Locale.forLanguageTag(locale)
        tts.setSpeechRate(1.05f)
        tts.setPitch(1.0f)
        // Découpage par phrases : la limite de longueur du moteur est respectée.
        val chunks = text.split(Regex("(?<=[.!?…])\\s+")).flatMap { it.chunked(MAX_CHUNK) }.filter { it.isNotBlank() }
        chunks.forEachIndexed { i, chunk ->
            val id = "bulle-${System.nanoTime()}-$i"
            if (i == chunks.lastIndex) lastUtterance = id
            tts.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun stop() {
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()

    private companion object {
        const val GOOGLE_TTS = "com.google.android.tts"
        const val MAX_CHUNK = 3500
    }
}
