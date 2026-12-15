package fr.doubledammit.bulle.command

import fr.doubledammit.bulle.audio.Heard
import fr.doubledammit.bulle.audio.HeardWord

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

    // ------------------------------------------------ Écoute hors ligne (Vosk)

    /**
     * Grammaire de veille pour Vosk : « Bulle » (seul ou précédé de hé / dis / ok) et des mots qui
     * lui ressemblent. Ces concurrents absorbent « boule », « bu », « nul », « bus »… qui, sans eux,
     * seraient pris pour « Bulle ». Mesuré sur 18 phrases de test : 8 appels sur 8 reconnus, aucun faux
     * réveil sur 10 phrases sans « Bulle » (contre 3 faux réveils avec « bulle » seul).
     */
    const val VOSK_GRAMMAR =
        "[\"bulle\", \"hé bulle\", \"dis bulle\", \"ok bulle\", \"boule\", \"bus\", \"bu\", \"nul\", \"pull\", \"bulles\", \"[unk]\"]"

    /** Seuils de confiance du mot « Bulle » selon la sensibilité choisie (0 basse, 1 normale, 2 haute). */
    fun minConfidence(sensitivity: Int): Double = when (sensitivity) {
        0 -> 0.70
        2 -> 0.40
        else -> 0.55
    }

    /** « Bulle » dans un résultat de la grammaire de veille, s'il est assez sûr ; sinon null. */
    fun inGrammarResult(heard: Heard, minConf: Double): HeardWord? =
        heard.words.firstOrNull { (it.word == "bulle" || it.word == "bulles") && it.conf >= minConf }

    /** « Bulle » apparaît dans un texte provisoire de la grammaire (indice seulement, jamais une décision). */
    fun inPartial(text: String): Boolean = Regex("\\bbulles?\\b").containsMatchIn(text)

    private val leading = Regex("^(?:(?:et|eh|hé|he|hey|dis|dit|ok|okay|des|allo|allô)\\s+)?bulles?\\b[\\s,.!?]*", RegexOption.IGNORE_CASE)

    /** Retire « Bulle » (et « hé / dis / ok » devant) en tête d'une phrase transcrite. */
    fun stripLeading(text: String): String = text.trim().replace(leading, "").trim()
}
