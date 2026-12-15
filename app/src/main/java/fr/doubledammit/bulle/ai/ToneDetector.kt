package fr.doubledammit.bulle.ai

import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.Expression

/**
 * Devine le ton d'une réponse pour adapter l'expression de la masse :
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
    private val teasing = Regex(
        "\\b(haha+|hihi+|hehe+|mdr|petit malin|petite maligne|je plaisante|je rigole|tu crois|ah bon|mouais|" +
            "pas mal pour un humain|evidemment voyons|bien tente|tu me cherches|qui sait|devine)\\b",
    )
    private val emphatic = Regex(
        "\\b(ecoute moi|ecoute bien|retiens bien|crois moi|franchement|honnetement|sincerement|je te le dis|" +
            "c est important|vraiment important|fais attention|il faut absolument|je compte sur toi)\\b",
    )
    private val positive = Regex(
        "\\b(super|genial|bravo|parfait|excellent|avec plaisir|felicitations|trop bien|carrement|" +
            "top|chouette|formidable|bien sur|evidemment|bonne nouvelle|youpi|ca marche)\\b",
    )

    private val addressed = Regex("(^|\\s)(tu|toi|t es|t as|ton|ta|tes|te)(\\s|$)")

    /** Question posée directement à Bulle (« tu… », « toi… ») : elle répondra en te regardant. */
    fun isAddressedToBulle(question: String): Boolean = addressed.containsMatchIn(CommandParser.normalize(question))

    /**
     * Ton d'une réponse : celui annoncé par l'IA (ligne « TON: »), sinon deviné ; une réponse neutre
     * à une question posée directement devient « je te regarde ».
     */
    fun forReply(answer: String, question: String): Expression {
        val tone = MessageParser.tone(answer) ?: detect(MessageParser.withoutSearchLine(answer))
        return if (tone == Expression.NEUTRAL && isAddressedToBulle(question)) Expression.INTENT else tone
    }

    /** Ton d'une phrase pendant la parole : la phrase colore l'expression si elle a un ton marqué. */
    fun forSentence(sentence: String, replyTone: Expression): Expression {
        val t = detect(sentence)
        return if (t == Expression.NEUTRAL || t == Expression.CURIOUS && replyTone != Expression.NEUTRAL) replyTone else t
    }

    fun detect(reply: String, isError: Boolean = false): Expression {
        if (isError) return Expression.UNSURE
        if (MessageParser.parse(reply).any { it is Segment.Code }) return Expression.FOCUSED
        val t = CommandParser.normalize(reply)
        if (unsure.containsMatchIn(t)) return Expression.UNSURE
        // Formules taquines ou clin d'œil écrit ;) 😏 😉.
        if (teasing.containsMatchIn(t) || reply.contains(";)") || reply.contains("😏") || reply.contains("😉")) return Expression.TEASING
        if (emphatic.containsMatchIn(t)) return Expression.INTENT
        val exclamations = reply.count { it == '!' }
        if (positive.containsMatchIn(t) || exclamations >= 2) return Expression.HAPPY
        if (technical.findAll(t).count() >= 2) return Expression.FOCUSED
        // Une réponse qui se termine par une question : curieux, attentif.
        if (reply.trim().endsWith("?")) return Expression.CURIOUS
        if (exclamations == 1) return Expression.HAPPY
        return Expression.NEUTRAL
    }
}
