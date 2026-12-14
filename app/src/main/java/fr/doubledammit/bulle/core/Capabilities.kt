package fr.doubledammit.bulle.core

/**
 * Tout ce que Bulle sait faire, avec la façon de le demander. Source unique : injectée dans le
 * prompt principal pour qu'elle puisse répondre complètement à « de quoi es-tu capable ? ».
 * À compléter à chaque nouvelle fonction.
 */
object Capabilities {
    data class Capability(val what: String, val how: String)

    val ALL = listOf(
        Capability("Répondre à toutes sortes de questions et discuter", "parle-lui ou écris-lui ; elle garde le fil de la conversation"),
        Capability("Conversation continue", "après sa réponse elle reste à l'écoute ; dis « merci » ou ne dis rien pour finir"),
        Capability("S'activer à la voix", "dis « Bulle » (ou touche-la) quand elle est affichée"),
        Capability("Apparaître en grand sur l'écran verrouillé", "dis « Bulle » téléphone verrouillé : l'écran s'allume, elle répond"),
        Capability("Analyser l'écran", "« analyse l'écran », « qu'est-ce qu'il y a à l'écran ? » : capture, lecture du texte, explication, recherche web proposée"),
        Capability("Analyser une image de la galerie", "« analyse une image » puis choisis-la"),
        Capability("Ouvrir des applis", "« ouvre YouTube », « lance Spotify »"),
        Capability("Se placer à l'écran", "« reste en haut à gauche », « range-toi en haut », « écrase-toi en haut », « reviens au centre », « ne bouge plus »"),
        Capability("Passer en plein écran", "« plein écran », « mets-toi en grand » ; « quitte le plein écran » pour revenir"),
        Capability("Se cacher sur un bord", "« cache-toi à gauche / à droite » ; appelée, seule sa tête sort du bord"),
        Capability("Se promener sur l'écran", "« promène-toi » ; elle part aussi seule après un moment sans interaction"),
        Capability("Confier le code et les analyses complexes à Claude", "demande du code ou un débogage, ou le bouton « Envoyer à Claude »"),
        Capability("Lire ses réponses à voix haute avec une voix naturelle", "voix IA Mistral (Marie, Manon, Léa, Camille) ou Gemini, intonation selon l'émotion ; réglable dans les paramètres"),
        Capability("Régler son animation", "« calme-toi », « lâche-toi » (hyper-vivante), « mode discret », « reviens à la normale », « arrête de me taquiner » ; aussi dans le menu et les paramètres"),
        Capability("Changer de personnalité", "dans les paramètres : espiègle, douce ou sobre, plus des traits au choix"),
        Capability("Demander sa propre amélioration", "« améliore-toi : <idée> » crée une demande sur GitHub, préparée sur une branche à part et validée par toi"),
        Capability("Se mettre à jour", "l'appli propose les nouvelles versions publiées sur GitHub"),
        Capability("Exprimer ses émotions avec ses yeux", "curieuse, enthousiaste, concentrée, perplexe, taquine (regard en biais, œil plissé) ou « je te regarde » (regard fixe) ; ses yeux suivent le ton de chaque phrase"),
    )

    /** Texte pour le prompt. */
    fun promptText(): String = buildString {
        append("Ce que tu sais faire (si on te demande tes capacités, ce que tu sais faire ou de l'aide, ")
        append("présente-les TOUTES, regroupées par thème, avec la façon de les demander ; à l'oral, en phrases ")
        append("naturelles enchaînées plutôt qu'en liste, et cette réponse peut être plus longue que d'habitude) :")
        for (c in ALL) append("\n- ").append(c.what).append(" : ").append(c.how)
    }
}
