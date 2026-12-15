package fr.doubledammit.bulle.audio

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File

/**
 * Voix neuronale hors ligne : Supertonic 3 (modèle int8) via sherpa-onnx. Gratuite, sans réseau
 * ni compte, sans limite ; 10 voix (0-4 féminines, 5-9 masculines). Le moteur est chargé à la
 * première phrase (une à deux secondes) puis gardé ; il est libéré après quelques minutes sans
 * parler pour rendre la mémoire. Appels bloquants : hors du thread principal.
 */
object LocalTts {
    /** Noms affichés des 10 voix (ordre du fichier voice.bin : F1…F5 puis M1…M5). */
    val VOICES = listOf(
        "Féminine 1", "Féminine 2", "Féminine 3", "Féminine 4 (par défaut)", "Féminine 5",
        "Masculine 1", "Masculine 2", "Masculine 3", "Masculine 4", "Masculine 5",
    )

    /** Étapes de débruitage : 5 = rapide et déjà naturel (valeur de sherpa-onnx). */
    private const val STEPS = 5

    private var engine: OfflineTts? = null
    private var loadedFrom: String? = null
    private var lastUse = 0L

    /** Une phrase en WAV (PCM 16 bits), texte préparé pour la lecture (nombres, heures, unités…). */
    @Synchronized
    fun synthesize(modelDir: File, text: String, voice: Int, speed: Float): ByteArray {
        val tts = obtain(modelDir)
        val config = GenerationConfig(
            sid = voice.coerceIn(0, maxOf(0, tts.numSpeakers() - 1)),
            speed = speed.coerceIn(0.7f, 1.4f),
            numSteps = STEPS,
            extra = mapOf("lang" to "fr"),
        )
        val audio = tts.generateWithConfig(FrenchSpeech.normalize(text), config)
        lastUse = SystemClock.elapsedRealtime()
        if (audio.samples.isEmpty()) throw IllegalStateException("La voix hors ligne n'a rien produit.")
        return Pcm.wav(Pcm.fromFloats(audio.samples), audio.sampleRate)
    }

    /** Charge le moteur à l'avance (pendant que l'IA réfléchit). */
    @Synchronized
    fun warm(modelDir: File) {
        obtain(modelDir)
        lastUse = SystemClock.elapsedRealtime()
    }

    /** Libère le moteur s'il n'a pas servi depuis `idleMs` (mémoire rendue au téléphone). */
    @Synchronized
    fun releaseIfIdle(idleMs: Long) {
        val e = engine ?: return
        if (SystemClock.elapsedRealtime() - lastUse < idleMs) return
        e.release()
        engine = null
        loadedFrom = null
    }

    private fun obtain(dir: File): OfflineTts {
        val path = dir.absolutePath
        engine?.let { if (loadedFrom == path) return it }
        engine?.release()
        engine = null
        fun f(name: String) = File(dir, name).absolutePath
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = f("duration_predictor.int8.onnx"),
                    textEncoder = f("text_encoder.int8.onnx"),
                    vectorEstimator = f("vector_estimator.int8.onnx"),
                    vocoder = f("vocoder.int8.onnx"),
                    ttsJson = f("tts.json"),
                    unicodeIndexer = f("unicode_indexer.bin"),
                    voiceStyle = f("voice.bin"),
                ),
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                debug = false,
                provider = "cpu",
            ),
        )
        val tts = OfflineTts(assetManager = null, config = config)
        engine = tts
        loadedFrom = path
        return tts
    }
}
