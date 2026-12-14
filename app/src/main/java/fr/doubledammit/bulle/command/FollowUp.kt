package fr.doubledammit.bulle.command

/** Relance après une réponse : reconnaît les phrases qui terminent la conversation. */
object FollowUp {
    private val endings = Regex(
        "^(non )?(merci( beaucoup| bien| bulle)?|c est (tout|bon|parfait|ok)|ca ira|ca va aller|rien|non|" +
            "stop|arrete|laisse tomber|pas besoin|ok merci|d accord merci|super merci|top merci|a plus|bye|au revoir)( bulle)?$",
    )

    fun isEnding(text: String): Boolean = endings.matches(CommandParser.normalize(text).trim())
}
