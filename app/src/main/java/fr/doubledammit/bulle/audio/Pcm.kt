package fr.doubledammit.bulle.audio

import java.io.ByteArrayOutputStream

/** Son brut (PCM 16 bits mono) : conversions et fichier WAV. Calcul pur, testable. */
object Pcm {
    /** Échantillons flottants (-1..1, voix de synthèse) → PCM 16 bits, saturés proprement. */
    fun fromFloats(samples: FloatArray): ShortArray = ShortArray(samples.size) { i ->
        (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
    }

    /** Petit-boutiste, comme dans un WAV. */
    fun toBytes(pcm: ShortArray): ByteArray {
        val out = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val v = pcm[i].toInt()
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Fichier WAV complet (en-tête RIFF de 44 octets + données). */
    fun wav(pcm: ShortArray, sampleRate: Int): ByteArray {
        val data = toBytes(pcm)
        val out = ByteArrayOutputStream(44 + data.size)
        fun str(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun int32(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun int16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        str("RIFF")
        int32(36 + data.size)
        str("WAVE")
        str("fmt ")
        int32(16)
        int16(1) // PCM
        int16(1) // mono
        int32(sampleRate)
        int32(sampleRate * 2)
        int16(2)
        int16(16)
        str("data")
        int32(data.size)
        out.write(data)
        return out.toByteArray()
    }

    /** Assemble des trames en un seul tableau. */
    fun concat(frames: List<ShortArray>): ShortArray {
        val out = ShortArray(frames.sumOf { it.size })
        var at = 0
        for (f in frames) {
            f.copyInto(out, at)
            at += f.size
        }
        return out
    }

    /** Extrait à partir de `seconds` (fin du mot « Bulle »), borné au son disponible. */
    fun from(pcm: ShortArray, seconds: Double, sampleRate: Int): ShortArray {
        val start = (seconds * sampleRate).toInt().coerceIn(0, pcm.size)
        return pcm.copyOfRange(start, pcm.size)
    }
}
