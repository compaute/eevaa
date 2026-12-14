package fr.doubledammit.bulle.ai

sealed interface Segment {
    data class Text(val text: String) : Segment
    data class Code(val code: String, val language: String) : Segment
}

/** Réponse découpée : texte, blocs de code, requête de recherche suggérée. */
object MessageParser {
    private val fence = Regex("^```([\\w#+.\\-]*)[^\\n]*\\n([\\s\\S]*?)^```[ \\t]*$", RegexOption.MULTILINE)
    private val openFence = Regex("^```([\\w#+.\\-]*)[^\\n]*\\n", RegexOption.MULTILINE)
    private val searchLine = Regex("^\\s*RECHERCHE\\s*:\\s*(.+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val actionLine = Regex("^\\s*ACTION\\s*:\\s*(.+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

    /** Ordre détecté par l'IA (ligne « ACTION: … »), à exécuter par l'appli. */
    fun action(reply: String): String? = actionLine.find(reply)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"', ' ')?.ifEmpty { null }

    /** Requête de recherche web proposée par la vision (ligne « RECHERCHE: … »). */
    fun searchQuery(reply: String): String? = searchLine.findAll(reply).lastOrNull()?.groupValues?.get(1)?.trim()?.ifEmpty { null }

    /** Réponse sans les lignes techniques « RECHERCHE: … » et « ACTION: … ». */
    fun withoutSearchLine(reply: String) = reply.replace(searchLine, "").replace(actionLine, "").trim()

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
