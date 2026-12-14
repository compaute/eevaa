package fr.doubledammit.bulle.audio

import android.util.Base64
import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.Http
import fr.doubledammit.bulle.core.Expression
import org.json.JSONObject

/**
 * Voix naturelle par Mistral (Voxtral TTS, clé Mistral de l'utilisateur). Voix françaises :
 * Marie (avec variantes d'émotion, choisies selon l'expression de Bulle), Manon, Léa, Camille.
 * Renvoie un MP3. Appels bloquants : hors du thread principal.
 */
class MistralTts(private val apiKey: String) {

    fun synthesize(text: String, voice: String, expression: Expression): ByteArray {
        val voiceId = voiceIdFor(voice, expression)
        var last: AiException? = null
        for (model in (listOfNotNull(working) + MODELS).distinct()) {
            try {
                val json = Http.postJson(URL, mapOf("Authorization" to "Bearer $apiKey"), body(model, text, voiceId), 60_000)
                val data = json.optString("audio_data")
                if (data.isEmpty()) throw AiException("Mistral TTS : pas d'audio dans la réponse.")
                working = model
                return Base64.decode(data, Base64.DEFAULT)
            } catch (e: AiException) {
                last = e
                // Modèle inconnu : on essaie le suivant ; clé, quota, réseau : on arrête.
                if (e.status != 404 && e.status != 400 && e.status != 422) throw e
            }
        }
        throw last ?: AiException("Mistral TTS indisponible.")
    }

    companion object {
        const val URL = "https://api.mistral.ai/v1/audio/speech"
        val MODELS = listOf("voxtral-mini-tts-2603", "voxtral-mini-tts-latest")

        @Volatile
        private var working: String? = null

        /** Voix « Marie (émotions) » : la variante suit l'expression de Bulle. */
        const val MARIE_EMOTIONS = "fr_marie"

        /** Voix proposées : identifiant → nom affiché. */
        val VOICES = linkedMapOf(
            MARIE_EMOTIONS to "Marie (émotions)",
            "voice_592" to "Marie",
            "voice_3137" to "Manon",
            "voice_589" to "Léa",
            "voice_3141" to "Camille",
        )

        fun voiceIdFor(voice: String, expression: Expression): String {
            if (voice != MARIE_EMOTIONS) return voice
            return when (expression) {
                Expression.HAPPY -> "fr_marie_happy"
                Expression.TEASING -> "fr_marie_excited"
                Expression.CURIOUS -> "fr_marie_curious"
                Expression.UNSURE -> "fr_marie_sad"
                Expression.NEUTRAL, Expression.FOCUSED, Expression.INTENT, Expression.ALERT -> "fr_marie_neutral"
            }
        }

        fun body(model: String, text: String, voiceId: String): JSONObject = JSONObject()
            .put("model", model)
            .put("input", text)
            .put("voice_id", voiceId)
            .put("response_format", "mp3")
    }
}
