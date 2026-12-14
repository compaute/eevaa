package fr.doubledammit.bulle.core

/** Intensité d'animation choisie par l'utilisateur (paramètres, menu rapide ou à la voix). */
enum class Intensity(val label: String, val factor: Double) {
    CALM("Calme", 0.55),
    STANDARD("Standard", 1.0),
    HYPER("Hyper-vivant", 1.45),
    ;

    fun next() = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

/**
 * Réglages d'expressivité (calcul pur) : intensité, regards taquins, mode discret.
 * Le mode discret (concentration) réduit fortement les mouvements parasites : pas de
 * promenade ni de coups d'œil spontanés, pas de regard en biais, cadence d'animation réduite.
 */
data class Liveliness(
    val intensity: Intensity = Intensity.STANDARD,
    val teasingEyes: Boolean = true,
    val discreet: Boolean = false,
) {
    /** Multiplicateur appliqué à l'agitation, aux frémissements, coups d'œil et sursauts. */
    val factor get() = if (discreet) 0.3 else intensity.factor

    val wanderAllowed get() = !discreet

    /** Sorties de tête spontanées depuis le bord (coups d'œil en douce). */
    val spontaneousPeeks get() = !discreet && intensity != Intensity.CALM

    /** Expression réellement jouée : sans regards taquins (ou en mode discret), la taquinerie reste neutre. */
    fun filter(e: Expression): Expression = if (e == Expression.TEASING && (!teasingEyes || discreet)) Expression.NEUTRAL else e
}
