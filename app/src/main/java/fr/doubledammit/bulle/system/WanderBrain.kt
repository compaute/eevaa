package fr.doubledammit.bulle.system

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Promenade « vivante » (calcul pur, testable) : trajets courbes avec
 * accélération et freinage doux, micro-changements de direction, pauses
 * d'observation pendant lesquelles le regard se balade.
 * Coordonnées en pixels écran (coin haut-gauche du compagnon).
 */
class WanderBrain(private val rng: Random = Random.Default) {
    var x = 0.0
        private set
    var y = 0.0
        private set
    var vx = 0.0
        private set
    var vy = 0.0
        private set
    var paused = false
        private set

    /** Regard pendant une pause d'observation (-1..1), null en marche. */
    var gazeX: Double? = null
        private set
    var gazeY: Double? = null
        private set

    private var tx = 0.0
    private var ty = 0.0
    private var hasTarget = false
    private var pauseLeft = 0.0
    private var gazeTimer = 0.0
    private var t = 0.0
    private val phase = rng.nextDouble() * Math.PI * 2

    fun reset(x: Double, y: Double) {
        this.x = x
        this.y = y
        vx = 0.0
        vy = 0.0
        hasTarget = false
        paused = false
        gazeX = null
        gazeY = null
    }

    /** Avance d'un pas ; `speed` en px/s ; bornes du coin haut-gauche. */
    fun step(dt: Double, minX: Double, maxX: Double, minY: Double, maxY: Double, speed: Double) {
        t += dt
        if (paused) {
            pauseLeft -= dt
            val damp = exp(-dt * 6)
            vx *= damp
            vy *= damp
            x = (x + vx * dt).coerceIn(minX, maxX)
            y = (y + vy * dt).coerceIn(minY, maxY)
            gazeTimer -= dt
            if (gazeTimer <= 0) {
                // Observe : regarde à droite, à gauche, en bas…
                gazeTimer = 0.6 + rng.nextDouble() * 0.9
                gazeX = rng.nextDouble() * 2 - 1
                gazeY = (rng.nextDouble() * 2 - 1) * 0.6
            }
            if (pauseLeft <= 0) {
                paused = false
                gazeX = null
                gazeY = null
                hasTarget = false
            }
            return
        }
        if (!hasTarget) pickTarget(minX, maxX, minY, maxY)
        val dx = tx - x
        val dy = ty - y
        val dist = hypot(dx, dy)
        if (dist < max(4.0, speed * 0.08)) {
            hasTarget = false
            if (rng.nextDouble() < 0.65) {
                paused = true
                pauseLeft = 1.2 + rng.nextDouble() * 2.0
                gazeTimer = 0.0
            }
            return
        }
        // Micro-changements de direction : le cap ondule autour de la cible.
        val wobble = 0.45 * sin(t * 1.1 + phase) + 0.2 * sin(t * 2.7)
        val ux = dx / dist
        val uy = dy / dist
        val dirX = ux * cos(wobble) - uy * sin(wobble)
        val dirY = ux * sin(wobble) + uy * cos(wobble)
        // Freinage à l'approche, départ en douceur : trajets fluides et courbes.
        val pace = speed * max(0.25, min(1.0, dist / (speed * 0.9)))
        val k = 1 - exp(-dt * 2.2)
        vx += (dirX * pace - vx) * k
        vy += (dirY * pace - vy) * k
        // Contre un bord, la position est bornée ; la vitesse reste continue et se réoriente vers la cible.
        x = (x + vx * dt).coerceIn(minX, maxX)
        y = (y + vy * dt).coerceIn(minY, maxY)
    }

    private fun pickTarget(minX: Double, maxX: Double, minY: Double, maxY: Double) {
        val w = maxX - minX
        val h = maxY - minY
        if (rng.nextDouble() < 0.45) {
            // Petit détour tout près.
            tx = (x + (rng.nextDouble() - 0.5) * w * 0.7).coerceIn(minX, maxX)
            ty = (y + (rng.nextDouble() - 0.5) * h * 0.5).coerceIn(minY, maxY)
        } else {
            tx = minX + rng.nextDouble() * w
            ty = minY + rng.nextDouble() * h
        }
        hasTarget = true
    }
}
