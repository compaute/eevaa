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
        Capability("Réveils et minuteurs", "« réveille-moi à 7 h », « alarme en semaine à 6 h 30 », « minuteur de 10 minutes », « annule le minuteur », « montre mes alarmes »"),
        Capability("Rappels", "« rappelle-moi d'appeler maman à 18 h », « rappelle-moi de sortir le linge dans 20 minutes »"),
        Capability("Appels et messages", "« appelle maman », « appelle le 06… », « envoie un message à Paul disant que j'arrive », « dis à Léa que… », aussi sur WhatsApp ; l'appli s'ouvre pré-remplie, tu valides d'un geste"),
        Capability("Itinéraires", "« emmène-moi à la gare », « itinéraire pour Tours »"),
        Capability("Musique et vidéos", "« mets de la musique », « joue du Daft Punk », « pause », « chanson suivante », « cherche des recettes sur YouTube »"),
        Capability("Lampe, volume et réglages", "« allume la lampe », « monte le son », « volume à 50 % », « mode vibreur », « ouvre le Wi-Fi / le Bluetooth / les paramètres »"),
        Capability("Heure, date, batterie et météo", "« quelle heure est-il », « quel jour on est », « batterie », « météo à Lyon demain », « va-t-il pleuvoir ? » (gratuit, sans clé)"),
        Capability("Notes et liste de courses", "« note que… », « lis mes notes », « ajoute du lait à la liste de courses », « qu'est-ce qu'il y a sur ma liste »"),
        Capability("Agenda et photos", "« ajoute un rendez-vous chez le dentiste demain à 14 h », « ouvre mon agenda », « prends une photo »"),
        Capability("Écoute sans bip et voix gratuite", "micro ouvert en continu hors ligne (mot « Bulle »), voix neuronale sur le téléphone, sans Internet"),
        Capability("Noter ce qu'elle n'a pas su faire", "les demandes ratées sont listées dans les paramètres et s'envoient en une fois comme demande d'amélioration"),
        Capability("Se placer à l'écran", "« reste en haut à gauche », « range-toi en haut », « écrase-toi en haut », « reviens au centre », « ne bouge plus »"),
        Capability("Passer en plein écran", "« plein écran », « mets-toi en grand » ; « quitte le plein écran » pour revenir"),
        Capability("Se cacher sur un bord", "« cache-toi à gauche / à droite » ; appelée, seule sa tête sort du bord"),
        Capability("Se promener sur l'écran", "« promène-toi » ; elle part aussi seule après un moment sans interaction"),
        Capability("Confier le code et les analyses complexes à Claude", "demande du code ou un débogage, ou le bouton « Envoyer à Claude »"),
        Capability("Lire ses réponses à voix haute avec une voix naturelle", "voix hors ligne gratuite (10 voix) par défaut, ou voix IA Mistral / Gemini ; réglable dans les paramètres"),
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
