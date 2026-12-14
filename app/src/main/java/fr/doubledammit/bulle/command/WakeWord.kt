package fr.doubledammit.bulle.command

/** Mot d'activation « Bulle » (avec les variantes fréquentes de la dictée). */
object WakeWord {
    private const val WORDS = "bulle|bulles|bule|bul|bull|boule|boules|bubulle"
    private val pattern = Regex("\\b($WORDS)\\b")
    private val inText = Regex("(?i)\\b($WORDS)\\b[\\s,.!?:;-]*")

    /** Position du mot dans la phrase normalisée, ou null s'il n'y est pas. */
    fun find(text: String): Int? = pattern.find(CommandParser.normalize(text))?.range?.first

    /**
     * Ce qui suit le mot « Bulle » dans la phrase d'origine (« Bulle, lance YouTube » → « lance YouTube »),
     * chaîne vide si rien ne suit, null si le mot n'a pas été dit.
     */
    fun after(text: String): String? {
        val m = inText.find(text) ?: return null
        return text.substring(m.range.last + 1).trim()
    }
}
