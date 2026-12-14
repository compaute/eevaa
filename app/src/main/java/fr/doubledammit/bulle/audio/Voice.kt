package fr.doubledammit.bulle.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Reconnaissance vocale (SpeechRecognizer). À utiliser sur le thread principal. */
class VoiceInput(private val context: Context) {
    interface Listener {
        fun onLevel(level: Double)
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private var recognizer: SpeechRecognizer? = null
    var isListening = false
        private set

    fun start(locale: String, listener: Listener) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("Reconnaissance vocale indisponible sur ce téléphone.")
            return
        }
        stop()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        isListening = true
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            // Android renvoie un niveau RMS d'environ -2 à 10 dB : ramené à 0..1.
            override fun onRmsChanged(rmsdB: Float) = listener.onLevel(((rmsdB + 2) / 12.0).coerceIn(0.0, 1.0))
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(listener::onPartial)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                listener.onFinal(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
            }

            override fun onError(error: Int) {
                isListening = false
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    listener.onFinal("")
                } else {
                    listener.onError(describe(error))
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        r.startListening(intent)
    }

    fun stop() {
        recognizer?.let {
            it.stopListening()
            it.destroy()
        }
        recognizer = null
        isListening = false
    }

    private fun describe(error: Int) = when (error) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Reconnaissance vocale : réseau indisponible."
        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Micro inaccessible : autorise-le dans l'application."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Le micro est déjà utilisé."
        else -> "Erreur de reconnaissance vocale ($error)."
    }
}

/** Synthèse vocale (lecture des réponses). */
class Speaker(context: Context) {
    private var ready = false
    private var pending: Pair<String, String>? = null
    private val tts = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        pending?.let { (text, locale) -> speak(text, locale) }
        pending = null
    }

    fun speak(text: String, locale: String) {
        if (text.isBlank()) return
        if (!ready) {
            pending = text to locale
            return
        }
        tts.language = Locale.forLanguageTag(locale)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bulle")
    }

    fun stop() {
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()
}
