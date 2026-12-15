package fr.doubledammit.bulle.audio

import org.json.JSONObject

/** Mot reconnu par Vosk : confiance (0..1) et instants (secondes depuis le début du son donné). */
data class HeardWord(val word: String, val conf: Double, val start: Double, val end: Double)

/** Résultat de Vosk décodé (JSON « text » / « partial » et liste des mots). Calcul pur, testable. */
data class Heard(val text: String, val words: List<HeardWord>) {
    companion object {
        val EMPTY = Heard("", emptyList())

        fun parse(json: String?): Heard {
            if (json.isNullOrBlank()) return EMPTY
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return EMPTY
            val words = ArrayList<HeardWord>()
            o.optJSONArray("result")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.optJSONObject(i) ?: continue
                    words += HeardWord(
                        w.optString("word"),
                        w.optDouble("conf", 1.0),
                        w.optDouble("start", 0.0),
                        w.optDouble("end", 0.0),
                    )
                }
            }
            val text = o.optString("text", o.optString("partial", ""))
            return Heard(clean(text), words)
        }

        /** Texte sans les mots inconnus de la grammaire (« [unk] ») ni espaces en trop. */
        fun clean(text: String) = text.replace("[unk]", " ").replace(Regex("\\s+"), " ").trim()
    }
}
