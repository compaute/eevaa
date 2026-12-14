package fr.doubledammit.bulle.improve

import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.Http
import fr.doubledammit.bulle.system.Updater
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Demande d'auto-amélioration : l'appli crée seulement une **Issue** GitHub étiquetée
 * `self-improve` (jamais de code, jamais de push). Côté GitHub, le workflow
 * `.github/workflows/self-improve.yml` prépare le travail sur une branche dédiée
 * `self-improve/issue-N`, vérifie la compilation et les tests, puis ouvre une Pull Request
 * en brouillon : rien n'arrive sur `main` ni sur le téléphone sans validation humaine.
 *
 * Deux voies :
 *  - jeton GitHub (optionnel, à droits limités aux Issues du dépôt, chiffré sur le téléphone) :
 *    l'Issue est créée directement ;
 *  - sans jeton : la page « nouvelle Issue » s'ouvre pré-remplie, il reste à appuyer sur « Submit ».
 */
object SelfImprove {
    const val LABEL = "self-improve"
    private const val MAX_REQUEST = 2000

    data class Draft(val title: String, val body: String)

    data class Created(val number: Int, val url: String)

    /** Masque tout ce qui ressemble à une clé ou un jeton avant envoi (une Issue est lisible publiquement). */
    fun redactSecrets(text: String): String = SECRET.replace(text, "[clé masquée]")

    private val SECRET = Regex(
        "(sk-ant-[A-Za-z0-9_-]{10,}|sk-mel-[A-Za-z0-9_-]{10,}|sk-[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{30,}|" +
            "gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,})",
    )

    fun draft(request: String, appVersion: String, androidVersion: String, device: String): Draft {
        val clean = redactSecrets(request.trim()).take(MAX_REQUEST)
        val firstLine = clean.lineSequence().first().trim().trimEnd('.', '!', '?')
        val title = "[self-improve] " + (if (firstLine.length > 70) firstLine.take(67).trimEnd() + "…" else firstLine)
        val body = buildString {
            appendLine("## Demande")
            appendLine(clean)
            appendLine()
            appendLine("## Contexte")
            appendLine("- Version de l'appli : $appVersion")
            appendLine("- Android : $androidVersion ($device)")
            appendLine("- Envoyée depuis Bulle de Pixel (commande « Améliore-toi »)")
            appendLine()
            appendLine("## Garde-fous (rappel, appliqués par le workflow)")
            appendLine("- Travail uniquement sur la branche `self-improve/issue-<n>`, jamais directement sur `main`.")
            appendLine("- Compilation + tests unitaires obligatoires ; Pull Request en brouillon, fusion manuelle.")
            appendLine("- Clés API, chiffrement, signature, autorisations Android et workflows : intouchables sans l'étiquette `security-approved` posée par le propriétaire.")
        }
        return Draft(title, body)
    }

    /** Page GitHub « nouvelle Issue » pré-remplie (aucun jeton nécessaire). */
    fun newIssueUrl(d: Draft, repo: String = Updater.REPOSITORY): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        return "https://github.com/$repo/issues/new?labels=$LABEL&title=${enc(d.title)}&body=${enc(d.body)}"
    }

    fun requestBody(d: Draft): JSONObject = JSONObject()
        .put("title", d.title)
        .put("body", d.body)
        .put("labels", JSONArray().put(LABEL))

    /** Crée l'Issue avec le jeton (appel bloquant : hors du thread principal). */
    fun createIssue(token: String, d: Draft, repo: String = Updater.REPOSITORY): Created {
        val json = Http.postJson(
            "https://api.github.com/repos/$repo/issues",
            mapOf(
                "Authorization" to "Bearer $token",
                "Accept" to "application/vnd.github+json",
                "X-GitHub-Api-Version" to "2022-11-28",
            ),
            requestBody(d), 30_000,
        )
        val number = json.optInt("number", -1)
        if (number <= 0) throw AiException("GitHub n'a pas créé l'Issue.")
        return Created(number, json.optString("html_url"))
    }
}
