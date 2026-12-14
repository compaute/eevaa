package fr.doubledammit.bulle.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class Role { USER, ASSISTANT }

/** Image jointe à un message (JPEG encodé en base64). */
data class ImageData(val base64: String, val mime: String = "image/jpeg")

data class ChatTurn(val role: Role, val text: String, val image: ImageData? = null)

class AiException(message: String, val status: Int? = null) : Exception(message)

/** Contrat commun des fournisseurs. Appel bloquant : à lancer hors du thread principal. */
interface AiClient {
    val label: String
    fun complete(system: String, history: List<ChatTurn>): String
}

object Http {
    fun postJson(url: String, headers: Map<String, String>, body: JSONObject, timeoutMs: Int): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("content-type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status !in 200..299) throw AiException(errorMessage(json) ?: statusHint(status), status)
            return json ?: throw AiException("Réponse illisible du fournisseur.")
        } catch (e: IOException) {
            throw AiException("Connexion impossible (${e.javaClass.simpleName}). Vérifie le réseau.")
        } finally {
            conn.disconnect()
        }
    }

    fun errorMessage(json: JSONObject?): String? {
        if (json == null) return null
        // Mistral : {"detail": "..."} ou {"message": "..."} au premier niveau.
        val detail = json.opt("detail")
        if (detail is String && detail.isNotBlank()) return detail
        if (detail is org.json.JSONArray && detail.length() > 0) {
            return detail.optJSONObject(0)?.optString("msg")?.takeIf { it.isNotBlank() } ?: detail.toString()
        }
        json.optString("message").takeIf { it.isNotBlank() && json.opt("error") == null }?.let { return it }
        val err = json.opt("error") ?: return null
        return when (err) {
            is JSONObject -> err.optString("message").takeIf { it.isNotBlank() }
            is String -> err
            else -> null
        }
    }

    fun statusHint(code: Int) = when (code) {
        401, 403 -> "Clé API refusée."
        404 -> "Modèle introuvable : vérifie son nom dans les paramètres."
        429 -> "Quota ou limite de débit atteint."
        in 500..599 -> "Le service du fournisseur est indisponible."
        else -> "Requête refusée (HTTP $code)."
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/**
 * Assistant principal via l'API Chat Completions d'OpenAI, avec vision.
 * Sert aussi aux fournisseurs compatibles (Melious) via une autre URL de base.
 */
class OpenAiClient(
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String = "https://api.openai.com/v1",
    override val label: String = "OpenAI",
) : AiClient {
    override fun complete(system: String, history: List<ChatTurn>): String {
        val json = Http.postJson(
            "$baseUrl/chat/completions",
            mapOf("authorization" to "Bearer $apiKey"),
            buildBody(model, system, history, fastReasoning = label == "OpenAI"), 90_000,
        )
        return parse(json)
    }

    companion object {
        fun buildBody(model: String, system: String, history: List<ChatTurn>, fastReasoning: Boolean = false): JSONObject {
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            for (t in history) {
                val role = if (t.role == Role.USER) "user" else "assistant"
                val content: Any = if (t.image == null) t.text else JSONArray()
                    .put(JSONObject().put("type", "text").put("text", t.text))
                    .put(
                        JSONObject().put("type", "image_url").put(
                            "image_url", JSONObject().put("url", "data:${t.image.mime};base64,${t.image.base64}"),
                        ),
                    )
                messages.put(JSONObject().put("role", role).put("content", content))
            }
            val body = JSONObject().put("model", model).put("messages", messages)
            // GPT-5 : réflexion minimale pour des réponses vocales rapides.
            if (fastReasoning && model.startsWith("gpt-5")) body.put("reasoning_effort", "minimal")
            return body
        }

        fun parse(json: JSONObject): String {
            val text = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            return text.trim().ifEmpty { throw AiException("Réponse vide du modèle.") }
        }
    }
}

/** Assistant principal via Gemini (generateContent, avec vision). */
class GeminiClient(private val apiKey: String, private val model: String) : AiClient {
    override val label = "Gemini"

    override fun complete(system: String, history: List<ChatTurn>): String {
        val json = Http.postJson(
            "https://generativelanguage.googleapis.com/v1beta/models/${Http.encode(model)}:generateContent",
            mapOf("x-goog-api-key" to apiKey),
            buildBody(system, history), 90_000,
        )
        return parse(json)
    }

    companion object {
        fun buildBody(system: String, history: List<ChatTurn>): JSONObject {
            val contents = JSONArray()
            for (t in history) {
                val parts = JSONArray().put(JSONObject().put("text", t.text))
                t.image?.let {
                    parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", it.mime).put("data", it.base64)))
                }
                contents.put(JSONObject().put("role", if (t.role == Role.USER) "user" else "model").put("parts", parts))
            }
            return JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
        }

        fun parse(json: JSONObject): String {
            val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val text = buildString {
                if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }
            return text.trim().ifEmpty { throw AiException("Réponse vide de Gemini (contenu peut-être filtré).") }
        }
    }
}

/** Délégation des tâches complexes à Claude (Messages API, avec vision). */
class ClaudeClient(private val apiKey: String, private val model: String) : AiClient {
    override val label = "Claude"

    override fun complete(system: String, history: List<ChatTurn>): String {
        val json = Http.postJson(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
            buildBody(model, system, history), 180_000,
        )
        return parse(json)
    }

    companion object {
        const val MAX_TOKENS = 4096

        fun buildBody(model: String, system: String, history: List<ChatTurn>): JSONObject {
            val messages = JSONArray()
            for (t in history) {
                val content = JSONArray()
                t.image?.let {
                    content.put(
                        JSONObject().put("type", "image").put(
                            "source",
                            JSONObject().put("type", "base64").put("media_type", it.mime).put("data", it.base64),
                        ),
                    )
                }
                content.put(JSONObject().put("type", "text").put("text", t.text))
                messages.put(JSONObject().put("role", if (t.role == Role.USER) "user" else "assistant").put("content", content))
            }
            return JSONObject().put("model", model).put("max_tokens", MAX_TOKENS).put("system", system).put("messages", messages)
        }

        fun parse(json: JSONObject): String {
            val blocks = json.optJSONArray("content")
            val text = buildList {
                if (blocks != null) for (i in 0 until blocks.length()) {
                    val b = blocks.optJSONObject(i) ?: continue
                    if (b.optString("type") == "text") add(b.optString("text"))
                }
            }.joinToString("\n").trim()
            return text.ifEmpty { throw AiException("Réponse vide de Claude.") }
        }
    }
}
