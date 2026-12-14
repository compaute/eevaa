package fr.doubledammit.bulle.audio

import android.util.Base64
import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.Http
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Voix naturelle par Gemini TTS (API Interactions de Google, clé Gemini de l'utilisateur).
 * Le style (« chaleureuse et souriante »…) guide l'intonation ; la voix est un nom prédéfini.
 * Appels bloquants : hors du thread principal.
 */
class GeminiTts(private val apiKey: String) {

    /** Synthétise `text` ; renvoie un fichier WAV complet (24 kHz, mono, 16 bits). */
    fun synthesize(text: String, voice: String, style: String): ByteArray {
        var last: AiException? = null
        // Le premier modèle qui répond est retenu pour la suite (noms changeants selon les versions).
        val models = (listOfNotNull(working) + MODELS).distinct()
        for (model in models) {
            try {
                val json = Http.postJson(URL, mapOf("x-goog-api-key" to apiKey), body(model, text, voice, style), 60_000)
                val audio = extractAudio(json) ?: throw AiException("Gemini TTS : pas d'audio dans la réponse.")
                working = model
                return asWav(audio)
            } catch (e: AiException) {
                last = e
                // Modèle inconnu ou retiré : on essaie le suivant ; autre erreur (clé, quota, réseau) : on arrête.
                if (e.status != 404 && e.status != 400) throw e
            }
        }
        throw last ?: AiException("Gemini TTS indisponible.")
    }

    companion object {
        const val URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
        val MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview")

        @Volatile
        private var working: String? = null

        const val SAMPLE_RATE = 24_000

        fun body(model: String, text: String, voice: String, style: String): JSONObject {
            val item = JSONObject().put("type", "text").put("text", text)
            if (style.isNotBlank()) {
                item.put("annotations", JSONArray().put(JSONObject().put("type", "speech_metadata").put("style", style)))
            }
            return JSONObject()
                .put("model", model)
                .put("input", JSONArray().put(JSONObject().put("type", "user_input").put("content", JSONArray().put(item))))
                .put("response_format", JSONObject().put("type", "audio"))
                .put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", voice))))
        }

        /**
         * Audio base64 de la réponse : `steps[].content[]` de type « audio » (format Interactions),
         * ou `candidates[].content.parts[].inlineData` (ancien format), cherché en profondeur.
         */
        fun extractAudio(json: JSONObject): ByteArray? = findAudio(json)?.let { Base64.decode(it, Base64.DEFAULT) }

        fun findAudio(node: Any?): String? {
            when (node) {
                is JSONObject -> {
                    if (node.optString("type") == "audio" && node.optString("data").isNotEmpty()) return node.optString("data")
                    for (k in listOf("inlineData", "inline_data")) {
                        val d = node.optJSONObject(k)
                        if (d != null && d.optString("mimeType", d.optString("mime_type")).startsWith("audio") &&
                            d.optString("data").isNotEmpty()
                        ) return d.optString("data")
                    }
                    var found: String? = null
                    for (key in node.keys()) {
                        // On garde le dernier morceau audio trouvé (la sortie finale du modèle).
                        findAudio(node.opt(key))?.let { found = it }
                    }
                    return found
                }
                is JSONArray -> {
                    var found: String? = null
                    for (i in 0 until node.length()) findAudio(node.opt(i))?.let { found = it }
                    return found
                }
                else -> return null
            }
        }

        /** WAV déjà complet (en-tête RIFF) gardé tel quel ; PCM brut 16 bits mono emballé en WAV. */
        fun asWav(audio: ByteArray): ByteArray {
            if (audio.size >= 12 && String(audio, 0, 4, Charsets.US_ASCII) == "RIFF") return audio
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII)); putInt(36 + audio.size)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII)); putInt(16)
                putShort(1); putShort(1); putInt(SAMPLE_RATE); putInt(SAMPLE_RATE * 2); putShort(2); putShort(16)
                put("data".toByteArray(Charsets.US_ASCII)); putInt(audio.size)
            }.array()
            return header + audio
        }
    }
}
