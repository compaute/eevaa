package fr.doubledammit.bulle.ai

import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Zone

sealed interface Segment {
    data class Text(val text: String) : Segment
    data class Code(val code: String, val language: String) : Segment
}

/** Réponse découpée : texte, blocs de code, requête de recherche suggérée. */
object MessageParser {
    private val fence = Regex("^```([\\w#+.\\-]*)[^\\n]*\\n([\\s\\S]*?)^```[ \\t]*$", RegexOption.MULTILINE)
    private val openFence = Regex("^```([\\w#+.\\-]*)[^\\n]*\\n", RegexOption.MULTILINE)
    private val searchLine = Regex("^\\s*RECHERCHE\\s*:\\s*(.+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val zoneLine = Regex(
        "^\\s*ZONE\\s*:\\s*(\\d{1,4})\\s*[,; ]\\s*(\\d{1,4})\\s*[,; ]\\s*(\\d{1,4})\\s*[,; ]\\s*(\\d{1,4}).*$",
        setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE),
    )
    private val anyZoneLine = Regex("^\\s*ZONE\\s*:.*$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val toneLine = Regex("^\\s*TON\\s*:\\s*([\\p{L}_-]+).*$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val actionLine = Regex("^\\s*ACTION\\s*:\\s*(.+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

    /** Ordre détecté par l'IA (ligne « ACTION: … »), à exécuter par l'appli. */
    fun action(reply: String): String? = actionLine.find(reply)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"', ' ')?.ifEmpty { null }

    /** Requête de recherche web proposée par la vision (ligne « RECHERCHE: … »). */
    fun searchQuery(reply: String): String? = searchLine.findAll(reply).lastOrNull()?.groupValues?.get(1)?.trim()?.ifEmpty { null }

    /**
     * Zone d'intérêt estimée par la vision (ligne « ZONE: x1,y1,x2,y2 » en millièmes
     * de l'image), en fractions 0..1. Null si absente, invalide ou couvrant presque tout l'écran.
     */
    fun zone(reply: String): Zone? {
        val m = zoneLine.findAll(reply).lastOrNull() ?: return null
        val v = m.groupValues.drop(1).map { it.toDouble().coerceIn(0.0, 1000.0) / 1000.0 }
        var l = minOf(v[0], v[2])
        var r = maxOf(v[0], v[2])
        var t = minOf(v[1], v[3])
        var b = maxOf(v[1], v[3])
        if (r - l <= 0.0 || b - t <= 0.0) return null
        if ((r - l) * (b - t) > 0.85) return null
        // Taille minimale : une cible trop petite reste visible et encadrable.
        if (r - l < MIN_ZONE) {
            val c = (l + r) / 2
            l = (c - MIN_ZONE / 2).coerceIn(0.0, 1 - MIN_ZONE)
            r = l + MIN_ZONE
        }
        if (b - t < MIN_ZONE) {
            val c = (t + b) / 2
            t = (c - MIN_ZONE / 2).coerceIn(0.0, 1 - MIN_ZONE)
            b = t + MIN_ZONE
        }
        return Zone(l, t, r, b)
    }

    private const val MIN_ZONE = 0.06

    /** Réponse sans les lignes techniques « RECHERCHE: … », « ACTION: … » et « ZONE: … ». */
    fun withoutSearchLine(reply: String) =
        reply.replace(searchLine, "").replace(actionLine, "").replace(anyZoneLine, "").replace(toneLine, "").trim()

    /** Ton annoncé par l'IA (ligne « TON: taquin »…), null si absent ou inconnu. */
    fun tone(reply: String): Expression? {
        val word = toneLine.find(reply)?.groupValues?.get(1) ?: return null
        // normalize() remplace « _ » et « - » par des espaces : on les remet pour les noms du protocole.
        return when (CommandParser.normalize(word).replace(' ', '_')) {
            "taquin", "taquine", "ironique", "provocateur", "provocatrice", "malicieux", "malicieuse", "ranjouer",
            "ranjouer_taquin", "teasing" -> Expression.TEASING
            "appuye", "appuyee", "serieux", "serieuse", "regard", "insistant", "gaze_lock", "intent" -> Expression.INTENT
            "enthousiaste", "joyeux", "joyeuse", "content", "contente", "enthusiastic" -> Expression.HAPPY
            "curieux", "curieuse", "intrigue", "intriguee", "curious" -> Expression.CURIOUS
            "concentre", "concentree", "technique", "technical_focus", "technical" -> Expression.FOCUSED
            "perplexe", "triste", "incertain", "incertaine", "desole", "desolee", "perplexe_triste" -> Expression.UNSURE
            "alerte", "alert", "alert_error", "erreur", "danger" -> Expression.ALERT
            "neutre", "neutral" -> Expression.NEUTRAL
            else -> null
        }
    }

    fun parse(reply: String): List<Segment> {
        val out = ArrayList<Segment>()
        var cursor = 0
        for (m in fence.findAll(reply)) {
            addText(out, reply.substring(cursor, m.range.first))
            out += Segment.Code(m.groupValues[2].removeSuffix("\n"), m.groupValues[1])
            cursor = m.range.last + 1
        }
        var rest = reply.substring(cursor)
        // Bloc non refermé (réponse tronquée) : affiché comme du code.
        openFence.find(rest)?.let { m ->
            addText(out, rest.substring(0, m.range.first))
            out += Segment.Code(rest.substring(m.range.last + 1).trimEnd(), m.groupValues[1])
            rest = ""
        }
        addText(out, rest)
        return out
    }

    /** Texte à lire à voix haute : sans code ni symboles Markdown. */
    fun speakable(reply: String): String = parse(withoutSearchLine(reply)).joinToString(" ") {
        when (it) {
            is Segment.Text -> it.text
            is Segment.Code -> "Le code est affiché à l'écran."
        }
    }
        .replace(Regex("`([^`]*)`")) { it.groupValues[1] }
        .replace(Regex("[*_#>]+"), "")
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)")) { it.groupValues[1] }
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun addText(out: MutableList<Segment>, text: String) {
        val t = text.trim()
        if (t.isNotEmpty()) out += Segment.Text(t)
    }
}
