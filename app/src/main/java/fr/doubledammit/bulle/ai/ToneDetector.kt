package fr.doubledammit.bulle.ai

import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.Expression

/**
 * Devine le ton d'une réponse pour adapter l'expression du tas :
 * perplexe (« je ne sais pas »), concentré (code, technique),
 * enthousiaste (positif, exclamations), curieux (relance par une question).
 */
object ToneDetector {
    private val unsure = Regex(
        "\\b(je ne sais pas|je sais pas|aucune idee|je n ai pas (trouve|d information|acces|pu)|" +
            "je ne (peux|suis) pas (sur|certain|en mesure)|impossible de|pas d information|desole|" +
            "malheureusement|je ne trouve pas|pas de reponse|je l ignore|difficile a dire)\\b",
    )
    private val technical = Regex(
        "\\b(code|fonction|variable|classe|methode|compil\\w*|erreur de syntaxe|algorithme|requete|" +
            "parametre|commande|terminal|api|kotlin|python|javascript|sql|json)\\b",
    )
    private val positive = Regex(
        "\\b(super|genial|bravo|parfait|excellent|avec plaisir|felicitations|trop bien|carrement|" +
            "top|chouette|formidable|bien sur|evidemment|bonne nouvelle|youpi|ca marche)\\b",
    )

    fun detect(reply: String, isError: Boolean = false): Expression {
        if (isError) return Expression.UNSURE
        if (MessageParser.parse(reply).any { it is Segment.Code }) return Expression.FOCUSED
        val t = CommandParser.normalize(reply)
        if (unsure.containsMatchIn(t)) return Expression.UNSURE
        val exclamations = reply.count { it == '!' }
        if (positive.containsMatchIn(t) || exclamations >= 2) return Expression.HAPPY
        if (technical.findAll(t).count() >= 2) return Expression.FOCUSED
        // Une réponse qui se termine par une question : curieux, attentif.
        if (reply.trim().endsWith("?")) return Expression.CURIOUS
        if (exclamations == 1) return Expression.HAPPY
        return Expression.NEUTRAL
    }
}
