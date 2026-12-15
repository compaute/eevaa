package fr.doubledammit.bulle.audio

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Porte vocale : repère dans le flux continu du micro les passages où quelqu'un parle, d'après
 * l'énergie du signal comparée au bruit de fond. Le bruit de fond est le moment le plus calme des
 * 3 dernières secondes (une voix a toujours de petites pauses, un ventilateur jamais), suivi
 * vite quand il baisse et lentement quand il monte.
 * Seuls ces passages sont donnés à la reconnaissance vocale : en silence, presque aucun calcul.
 *
 * Trames de durée fixe (50 ms à 16 kHz = 800 échantillons). Calcul pur, testable.
 */
class VoiceGate(
    private val frameMs: Int = FRAME_MS,
    /** Écart (dB) au-dessus du bruit de fond pour ouvrir… */
    private val openMarginDb: Double = 9.0,
    /** … et pour rester ouverte (hystérésis). */
    private val keepMarginDb: Double = 5.0,
    /** Trames de voix consécutives nécessaires pour ouvrir (100 ms). */
    private val minVoicedFrames: Int = 2,
    /** Trames gardées avant l'ouverture, pour ne pas couper le début du premier mot. */
    private val preRollFrames: Int = 8,
    private val maxSegmentMs: Int = 15_000,
) {
    /** Résultat d'une trame : trames à donner à la reconnaissance, début et fin de passage. */
    class Step(val feed: List<ShortArray>, val started: Boolean, val ended: Boolean)

    private val preRoll = ArrayDeque<ShortArray>()
    private val recent = DoubleArray(FLOOR_WINDOW) { INITIAL_FLOOR_DB }
    private var recentAt = 0
    private var voicedRun = 0
    private var silentMs = 0
    private var segmentMs = 0

    /** Silence toléré dans une phrase avant de la considérer finie (modifiable selon le mode). */
    var hangoverMs = 700

    /** Bruit de fond estimé (dBFS). */
    var floorDb = INITIAL_FLOOR_DB
        private set

    /** Niveau de la dernière trame (dBFS). */
    var levelDb = SILENCE_DB
        private set

    var isOpen = false
        private set

    /** Niveau de voix au-dessus du bruit de fond, ramené à 0..1 (animations). */
    val voiceLevel: Double get() = ((levelDb - floorDb - 3.0) / 30.0).coerceIn(0.0, 1.0)

    fun push(frame: ShortArray): Step {
        levelDb = rmsDb(frame)
        recent[recentAt] = levelDb
        recentAt = (recentAt + 1) % FLOOR_WINDOW
        learnFloor()
        val above = levelDb - floorDb
        if (!isOpen) {
            preRoll.addLast(frame)
            while (preRoll.size > preRollFrames) preRoll.removeFirst()
            voicedRun = if (above >= openMarginDb && levelDb > MIN_SPEECH_DB) voicedRun + 1 else 0
            if (voicedRun >= minVoicedFrames) {
                isOpen = true
                silentMs = 0
                segmentMs = preRoll.size * frameMs
                val feed = preRoll.toList()
                preRoll.clear()
                return Step(feed, started = true, ended = false)
            }
            return IDLE
        }
        segmentMs += frameMs
        silentMs = if (above >= keepMarginDb) 0 else silentMs + frameMs
        if (silentMs >= hangoverMs || segmentMs >= maxSegmentMs) {
            close()
            return Step(listOf(frame), started = false, ended = true)
        }
        return Step(listOf(frame), started = false, ended = false)
    }

    /** Ferme le passage en cours sans attendre le silence (changement de mode, pause). */
    fun close() {
        isOpen = false
        voicedRun = 0
        silentMs = 0
        segmentMs = 0
        preRoll.clear()
    }

    /** Bruit de fond : vers le moment le plus calme récent, vite s'il baisse, lentement s'il monte. */
    private fun learnFloor() {
        var quiet = recent[0]
        for (v in recent) if (v < quiet) quiet = v
        val rate = if (quiet < floorDb) FALL_RATE else RISE_RATE
        floorDb = (floorDb + (quiet - floorDb) * rate).coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_MS = 50
        const val FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000

        private const val SILENCE_DB = -96.0
        private const val INITIAL_FLOOR_DB = -55.0
        private const val MIN_FLOOR_DB = -75.0
        private const val MAX_FLOOR_DB = -28.0

        /** En dessous, ce n'est jamais de la voix (micro très silencieux). */
        private const val MIN_SPEECH_DB = -58.0
        private const val FALL_RATE = 0.35
        private const val RISE_RATE = 0.03

        /** Fenêtre du bruit de fond : 3 s de trames. */
        private const val FLOOR_WINDOW = 3000 / FRAME_MS
        private val IDLE = Step(emptyList(), started = false, ended = false)

        /** Niveau efficace d'une trame en dBFS (0 = pleine échelle). */
        fun rmsDb(frame: ShortArray): Double {
            if (frame.isEmpty()) return SILENCE_DB
            var sum = 0.0
            for (s in frame) sum += s.toDouble() * s
            val rms = sqrt(sum / frame.size) / 32768.0
            return if (rms <= 1e-5) SILENCE_DB else 20 * log10(rms)
        }
    }
}
