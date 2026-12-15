package fr.doubledammit.bulle.audio

import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.Http
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Transcription précise d'une phrase par Mistral (Voxtral), avec la clé Mistral de l'utilisateur :
 * le son de la phrase déjà captée hors ligne est envoyé, le texte revient en une seconde environ.
 * Optionnelle : sans clé, ou en cas d'échec, le texte de Vosk est gardé. Appel bloquant.
 */
class MistralStt(private val apiKey: String) {

    fun transcribe(wav: ByteArray, language: String = "fr"): String {
        var last: AiException? = null
        for (model in (listOfNotNull(working) + MODELS).distinct()) {
            try {
                val text = post(model, wav, language)
                working = model
                return text
            } catch (e: AiException) {
                last = e
                // Modèle inconnu : on essaie le suivant ; clé, quota, réseau : on arrête.
                if (e.status != 400 && e.status != 404 && e.status != 422) throw e
            }
        }
        throw last ?: AiException("Transcription Mistral indisponible.")
    }

    private fun post(model: String, wav: ByteArray, language: String): String {
        val boundary = "bulle-" + System.nanoTime()
        val body = multipart(boundary, linkedMapOf("model" to model, "language" to language), "question.wav", "audio/wav", wav)
        val conn = (URL(URL_STT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6_000
            readTimeout = 12_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            conn.outputStream.use { it.write(body) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (status !in 200..299) {
                throw AiException("Transcription Mistral : ${Http.errorMessage(json) ?: "erreur HTTP $status"}", status)
            }
            return json?.optString("text").orEmpty().trim()
        } catch (e: java.io.IOException) {
            throw AiException("Transcription Mistral : réseau indisponible (${e.message}).")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val URL_STT = "https://api.mistral.ai/v1/audio/transcriptions"
        val MODELS = listOf("voxtral-mini-latest", "voxtral-mini-2507")

        @Volatile
        private var working: String? = null

        /** Corps multipart/form-data : champs texte puis le fichier. */
        fun multipart(boundary: String, fields: Map<String, String>, fileName: String, mime: String, file: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(file.size + 512)
            fun line(s: String) = out.write((s + "\r\n").toByteArray(Charsets.UTF_8))
            for ((k, v) in fields) {
                line("--$boundary")
                line("Content-Disposition: form-data; name=\"$k\"")
                line("")
                line(v)
            }
            line("--$boundary")
            line("Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"")
            line("Content-Type: $mime")
            line("")
            out.write(file)
            line("")
            line("--$boundary--")
            return out.toByteArray()
        }
    }
}
