package fr.doubledammit.bulle.fluid

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Micro-vie continue (calcul pur, testable) : EEVAA n'a jamais l'air figée.
 *  - clignements naturels et variés : simple, double, décalé (un œil après l'autre),
 *    œil plissé « curieux » quelques instants ;
 *  - petits coups d'œil rapides à gauche / à droite, puis retour ;
 *  - respiration lente de la masse ;
 *  - rythme des micro-ondulations (gouttelettes qui soulèvent la surface de la masse).
 */
class MicroLife(private val rng: Random) {
    enum class Blink { SINGLE, DOUBLE, LAGGED, SQUINT }

    /** Ouverture de chaque œil 0..1. */
    var openLeft = 1.0
        private set
    var openRight = 1.0
        private set

    /** Œil plissé (curiosité) : -1 gauche, 1 droite, 0 aucun. */
    var squintSide = 0
        private set

    /** Coup d'œil en cours (ajouté au regard), -1..1. */
    var glanceX = 0.0
        private set
    var glanceY = 0.0
        private set

    /** Respiration : variation relative de taille (≈ ±3 %). */
    var breath = 0.0
        private set

    var lastBlink = Blink.SINGLE
        private set

    private var time = 0.0
    private var blinkTimer = 1.5 + rng.nextDouble() * 2
    private var blinkT = -1.0
    private var squintLeft = 0.0
    private var glanceTimer = 2.0 + rng.nextDouble() * 2
    private var glanceLeft = 0.0
    private var glanceTargetX = 0.0
    private var glanceTargetY = 0.0
    private var shimmerAcc = 0.0
    private val breathPeriod = 3.4 + rng.nextDouble() * 0.8

    /**
     * `calm` 0..1 : 1 au repos (respiration ample, coups d'œil fréquents),
     * plus bas pendant l'écoute ou la réflexion.
     */
    /** Vivacité (intensité d'animation) : 0,3 discret … 1,45 hyper-vivant. */
    var vivacity = 1.0

    fun update(dt: Double, calm: Double, lock: Double = 0.0) {
        time += dt
        breath = 0.032 * calm.coerceIn(0.2, 1.0) * vivacity.coerceIn(0.4, 1.3) * sin(time * 2 * PI / breathPeriod)
        // Regard fixe : elle cligne beaucoup moins (attention soutenue).
        updateBlink(dt * (1 - 0.65 * lock.coerceIn(0.0, 1.0)))
        updateGlance(dt * (1 - lock.coerceIn(0.0, 1.0)) * vivacity, calm)
        updateSqueeze(dt)
    }

    /** « Mise au point » : les deux paupières se resserrent brièvement à l'entrée du regard fixe. */
    fun squeeze() {
        squeezeT = 0.0
    }

    private var squeezeT = -1.0

    private fun updateSqueeze(dt: Double) {
        if (squeezeT < 0) return
        squeezeT += dt
        // Paupières à mi-hauteur puis réouverture franche, en 0,3 s.
        val u = (squeezeT / SQUEEZE).coerceIn(0.0, 1.0)
        val o = 1 - 0.45 * sin(u * PI)
        openLeft = min(openLeft, o)
        openRight = min(openRight, o)
        if (squeezeT >= SQUEEZE) squeezeT = -1.0
    }

    /** Nombre de gouttelettes de frémissement à faire naître pendant ce pas (≈ 5 par seconde). */
    fun shimmerCount(dt: Double, calm: Double): Int {
        shimmerAcc += dt * 5.0 * calm.coerceIn(0.3, 1.0) * vivacity
        val n = shimmerAcc.toInt()
        shimmerAcc -= n
        return n
    }

    private fun updateBlink(dt: Double) {
        if (squintLeft > 0) {
            squintLeft -= dt
            if (squintLeft <= 0) squintSide = 0
        }
        if (blinkT >= 0) {
            blinkT += dt
            val closing = { t: Double -> abs(cos(min(1.0, t / DURATION) * PI)) }
            when (lastBlink) {
                Blink.LAGGED -> {
                    openLeft = if (blinkT < DURATION) closing(blinkT) else 1.0
                    val r = blinkT - LAG
                    openRight = if (r in 0.0..DURATION) closing(r) else 1.0
                    if (blinkT >= DURATION + LAG) endBlink()
                }
                Blink.DOUBLE -> {
                    val t = if (blinkT < DURATION) blinkT else blinkT - DURATION - 0.08
                    val o = if (t in 0.0..DURATION) closing(t) else 1.0
                    openLeft = o
                    openRight = o
                    if (blinkT >= DURATION * 2 + 0.08) endBlink()
                }
                else -> {
                    val o = closing(blinkT)
                    openLeft = o
                    openRight = o
                    if (blinkT >= DURATION) endBlink()
                }
            }
            return
        }
        // Hors clignement, les yeux sont grands ouverts : la « mise au point » ne fait que les
        // resserrer un instant (sinon ils resteraient mi-clos jusqu'au clignement suivant).
        openLeft = 1.0
        openRight = 1.0
        blinkTimer -= dt
        if (blinkTimer <= 0) {
            val r = rng.nextDouble()
            lastBlink = when {
                r < 0.55 -> Blink.SINGLE
                r < 0.72 -> Blink.DOUBLE
                r < 0.88 -> Blink.LAGGED
                else -> Blink.SQUINT
            }
            if (lastBlink == Blink.SQUINT) {
                // Pas de fermeture : un œil se plisse un instant, l'air de se demander quelque chose.
                squintSide = if (rng.nextBoolean()) -1 else 1
                squintLeft = 0.7 + rng.nextDouble() * 0.6
                blinkTimer = 1.5 + rng.nextDouble() * 3
            } else {
                blinkT = 0.0
            }
        }
    }

    private fun endBlink() {
        blinkT = -1.0
        openLeft = 1.0
        openRight = 1.0
        blinkTimer = 2.0 + rng.nextDouble() * 4.0
    }

    private fun updateGlance(dt: Double, calm: Double) {
        if (glanceLeft > 0) {
            glanceLeft -= dt
            if (glanceLeft <= 0) {
                glanceTargetX = 0.0
                glanceTargetY = 0.0
            }
        } else {
            glanceTimer -= dt * (0.4 + 0.6 * calm)
            if (glanceTimer <= 0) {
                // Petit coup d'œil rapide sur le côté, puis retour.
                glanceTimer = 2.5 + rng.nextDouble() * 4
                glanceLeft = 0.3 + rng.nextDouble() * 0.35
                glanceTargetX = (if (rng.nextBoolean()) 1.0 else -1.0) * (0.6 + 0.4 * rng.nextDouble())
                glanceTargetY = (rng.nextDouble() - 0.5) * 0.6
            }
        }
        // Saccade : mouvement d'œil très rapide.
        val k = 1 - kotlin.math.exp(-dt * 25)
        glanceX += (glanceTargetX - glanceX) * k
        glanceY += (glanceTargetY - glanceY) * k
    }

    private companion object {
        const val SQUEEZE = 0.3
        const val DURATION = 0.16
        const val LAG = 0.07
    }
}
