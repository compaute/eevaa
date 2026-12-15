package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.system.EdgeLife
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Goutte aplatie contre un bord latéral (calcul pur, testable) : profil d'épaisseur le long du
 * bord, respiration du halo et teinte du liseré, enrichis par la vie du bord ([EdgeLife]) :
 * réveil au toucher, micro-vagues de voix, clignement de surveillance, frisson d'impatience,
 * bouderie (la goutte s'affaisse), onde d'aplatissement, notification orange, alerte, sommeil.
 */
object DockSliver {
    /** Épaisseur maximale (fraction de la largeur de la vue). */
    const val MAX_THICKNESS = 0.92

    /** Respiration du halo 0,1..1 : lente et faible en sommeil, vive au toucher. */
    fun pulse(time: Double, edge: EdgeLife?): Double {
        val sleep = edge?.sleep ?: 0.0
        val t = phase(time, sleep)
        val glow = edge?.touchGlow ?: 0.0
        return ((0.55 + 0.45 * sin(t)) * (1 - 0.6 * sleep) * (edge?.watchBlink ?: 1.0) + 0.5 * glow).coerceIn(0.1, 1.0)
    }

    /** Teinte du liseré : rouge (alerte), violet terne (bouderie), vert néon sinon. */
    fun tone(alert: Boolean, edge: EdgeLife?): LiquidTone = when {
        alert || (edge?.alert ?: 0.0) > 0 -> LiquidTone.ALERT
        (edge?.sulk ?: 0.0) > 0 -> LiquidTone.VIOLET
        else -> LiquidTone.ENERGY
    }

    /** Position de la notification le long du bord (-1 en haut … 1 en bas), ou null. */
    fun notifyAt(edge: EdgeLife?): Double? = edge?.notify?.let { it * 2 - 1 }

    /**
     * Épaisseur de la goutte (fraction de la largeur de la vue) au point [u] du bord
     * (-1 en haut … 1 en bas) : profil de goutte aplatie, épais au milieu et effilé aux bouts,
     * parcouru de vagues lentes.
     */
    fun thickness(u: Double, time: Double, edge: EdgeLife?): Double {
        val sleep = edge?.sleep ?: 0.0
        val t = phase(time, sleep)
        val glow = edge?.touchGlow ?: 0.0
        val voice = edge?.voice ?: 0.0
        val enter = ((edge?.enter ?: 0.0) / EdgeLife.ENTER_S).coerceIn(0.0, 1.0)
        val sulking = (edge?.sulk ?: 0.0) > 0
        // Bouderie : la goutte s'affaisse vers le bas.
        val v = if (sulking) (u - 0.3) / 1.3 else u
        val profile = sqrt(max(0.0, 1 - v * v)) * (if (sulking) 0.85 else 1.0)
        // Vagues lentes ; la voix perçue ajoute des micro-vagues plus amples.
        val wave = sin(u * 9.0 - t * 2) * (0.04 + 0.12 * voice) + sin(u * 3.6 + t) * 0.035
        var w = profile * (0.4 + wave + 0.22 * glow + 0.45 * enter) * (1 - 0.25 * sleep)
        // Frisson d'impatience : ondulation serrée et rapide.
        if ((edge?.shiver ?: 0.0) > 0) w += profile * 0.07 * sin(u * 46 + time * 70)
        // Notification : renflement orange qui descend le long du bord.
        notifyAt(edge)?.let { n ->
            val d = (u - n) / 0.16
            w += 0.3 * exp(-d * d) * sqrt(max(0.0, 1 - u * u))
        }
        return w.coerceIn(0.0, MAX_THICKNESS)
    }

    private fun phase(time: Double, sleep: Double): Double {
        // Sommeil profond : souffle beaucoup plus lent.
        val period = 1.8 + 3.5 * sleep
        return time * 2 * PI / period
    }
}
