package fr.doubledammit.bulle.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal des demandes ratées : ce que Bulle n'a pas su faire (action impossible, contact introuvable,
 * IA qui répond « je ne peux pas »…). Visible dans les paramètres et envoyable en une fois comme
 * demande d'amélioration : plus besoin de s'en souvenir.
 */
class FailureLog(context: Context) {
    data class Entry(val at: Long, val request: String, val reason: String)

    private val prefs = context.applicationContext.getSharedPreferences("bulle_echecs", Context.MODE_PRIVATE)

    fun all(): List<Entry> {
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { Entry(it.optLong("at"), it.optString("q"), it.optString("r")) }
        }
    }

    fun add(request: String, reason: String) {
        if (request.isBlank()) return
        val entries = (all() + Entry(System.currentTimeMillis(), request.trim().take(300), reason.take(200))).takeLast(MAX)
        val arr = JSONArray()
        entries.forEach { arr.put(JSONObject().put("at", it.at).put("q", it.request).put("r", it.reason)) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun clear() = prefs.edit().remove(KEY).apply()

    companion object {
        private const val KEY = "echecs"
        private const val MAX = 50

        private val REFUSAL = Regex(
            "(?i)\\b(je ne (peux|sais|suis) pas (le |la |les |faire|régler|programmer|lancer|ouvrir|accéder|en mesure|capable|contrôler|envoyer|appeler)|" +
                "je n['’]ai pas (accès|la possibilité|les moyens|de moyen)|je ne suis pas (en mesure|capable)|impossible pour moi|" +
                "hors de (ma|mes) portée|je n['’]ai pas la capacité|je ne dispose pas)",
        )

        /** La réponse de l'IA dit qu'elle ne peut pas faire ce qui était demandé. */
        fun looksLikeRefusal(answer: String): Boolean = REFUSAL.containsMatchIn(answer)

        /** Texte de la demande d'amélioration qui regroupe les échecs (du plus récent au plus ancien). */
        fun report(entries: List<Entry>): String {
            val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE)
            return buildString {
                appendLine("Demandes que Bulle n'a pas su traiter : à rendre possibles (ou mieux comprises).")
                appendLine()
                for (e in entries.reversed()) {
                    appendLine("- « ${e.request} » (${fmt.format(Date(e.at))}) : ${e.reason}")
                }
            }.trim()
        }
    }
}
