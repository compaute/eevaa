package fr.doubledammit.bulle.core

/** États visuels de la masse liquide. */
enum class BubbleMode(val label: String) {
    IDLE("Repos"),
    WANDERING("Promenade"),
    DOCKED("Caché sur le bord"),
    LISTENING("Écoute"),
    THINKING("Réflexion"),
    SPEAKING("Réponse"),
    SQUASHED("Écrasé en haut"),
}

enum class Corner(val label: String) {
    TOP_LEFT("en haut à gauche"),
    TOP_RIGHT("en haut à droite"),
    BOTTOM_LEFT("en bas à gauche"),
    BOTTOM_RIGHT("en bas à droite"),
}

/** Posture / position demandée au compagnon. */
sealed interface Posture {
    /** Aimanté au bord, libre de partir en promenade après inactivité. */
    data object Free : Posture

    /** Se promène sur tout l'écran. */
    data object Wander : Posture

    /** Immobile dans un coin, sans errer. */
    data class Pinned(val corner: Corner) : Posture

    /** Aplati en nappe liquide contre le haut de l'écran. */
    data object SquashedTop : Posture

    /** Replié sur un bord latéral : fine ondulation verte. */
    data class Docked(val left: Boolean) : Posture

    /** Rangé en haut (ou en bas), dans le coin le plus proche de sa position. */
    data class Edge(val top: Boolean) : Posture

    /** Au centre de l'écran, immobile. */
    data object Center : Posture

    /** Plein écran : film liquide le long des bords de l'écran, la bulle au centre en haut, face à toi. */
    data object FullScreen : Posture
}

/** Ton / humeur exprimés par la masse (yeux, rebond, affaissement…). */
enum class Expression(val label: String) {
    NEUTRAL("Neutre"),
    CURIOUS("Curieux"),
    HAPPY("Enthousiaste"),
    FOCUSED("Concentré"),
    UNSURE("Perplexe"),

    /** Taquine / ironique / provocatrice : regard en biais, œil plissé, petits sursauts. */
    TEASING("Taquine"),

    /** « Je te regarde » : regard fixe et appuyé, pour insister ou répondre en face. */
    INTENT("Je te regarde"),

    /** Alerte / vrai problème : pulsation rouge #FF003C, yeux en croix. */
    ALERT("Alerte"),
    ;

    /** Nom dans le protocole de ton (spécification V1.2). */
    val protocolName
        get() = when (this) {
            NEUTRAL -> "NEUTRAL"
            CURIOUS -> "CURIOUS"
            HAPPY -> "ENTHUSIASTIC"
            FOCUSED -> "TECHNICAL_FOCUS"
            UNSURE -> "PERPLEXE_TRISTE"
            TEASING -> "RANJOUER_TAQUIN"
            INTENT -> "GAZE_LOCK"
            ALERT -> "ALERT_ERROR"
        }
}

/** Paramètres visuels instantanés consommés par le moteur de fluide. */
data class Visuals(
    val mode: BubbleMode,
    val audioLevel: Double = 0.0,
    val heat: Double = 0.0,
    val motionX: Double = 0.0,
    val motionY: Double = 0.0,
    val expression: Expression = Expression.NEUTRAL,
    /** Regard imposé (-1..1), sinon le regard suit le mouvement ou flâne. */
    val gazeX: Double? = null,
    val gazeY: Double? = null,
    /** Tête qui dépasse du bord (repli + appel) : clins d'œil. */
    val peeking: Boolean = false,
    /** Regard verrouillé sur l'utilisateur (« je te regarde »), en plus des cas automatiques. */
    val gazeLock: Boolean = false,
    /** Intensité d'animation (voir [Liveliness.factor]) : 0,3 discret … 1,45 hyper-vivant. */
    val liveliness: Double = 1.0,
    /** Statique dans un coin : ancrage ferme, zéro dérive, respiration contenue (#17). */
    val anchored: Boolean = false,
    /** Curiosité près d'un bord : mini-renflement de ce côté (-1 gauche, 1 droite, 0 aucun) (#27). */
    val lean: Double = 0.0,
    /**
     * Agglutination vers une zone analysée (#19) : direction du pseudopode liquide, de norme
     * 0 (aucun) à 1 (bras bien tendu).
     */
    val reachX: Double = 0.0,
    val reachY: Double = 0.0,
)

/** Rectangle (px écran, ou fraction 0..1 de l'image analysée). */
data class Zone(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}
