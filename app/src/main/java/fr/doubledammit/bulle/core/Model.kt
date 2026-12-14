package fr.doubledammit.bulle.core

/** États visuels du tas de pixels. */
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
}

/** Paramètres visuels instantanés consommés par le moteur de fluide. */
data class Visuals(
    val mode: BubbleMode,
    val audioLevel: Double = 0.0,
    val heat: Double = 0.0,
    val motionX: Double = 0.0,
    val motionY: Double = 0.0,
)
