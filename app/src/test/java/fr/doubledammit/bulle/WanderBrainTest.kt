package fr.doubledammit.bulle

import fr.doubledammit.bulle.system.WanderBrain
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class WanderBrainTest {
    @Test
    fun promenadeFluideBorneeAvecPauses() {
        val b = WanderBrain(Random(7))
        b.reset(500.0, 900.0)
        var pauses = 0
        var wasPaused = false
        var maxJump = 0.0
        var lastVx = 0.0
        var lastVy = 0.0
        var travelled = 0.0
        var px = b.x
        var py = b.y
        repeat(60 * 60) {
            b.step(1 / 60.0, 0.0, 800.0, 100.0, 1900.0, 110.0)
            assertTrue(b.x in 0.0..800.0 && b.y in 100.0..1900.0)
            if (b.paused && !wasPaused) pauses++
            wasPaused = b.paused
            maxJump = maxOf(maxJump, hypot(b.vx - lastVx, b.vy - lastVy))
            lastVx = b.vx
            lastVy = b.vy
            travelled += hypot(b.x - px, b.y - py)
            px = b.x
            py = b.y
        }
        assertTrue("des pauses d'observation", pauses >= 3)
        assertTrue("elle se déplace vraiment", travelled > 1500)
        // Accélération douce : pas de saut de vitesse brutal d'une frame à l'autre.
        assertTrue("vitesse lissée ($maxJump)", maxJump < 12)
    }

    @Test
    fun regardQuiSeBaladePendantLaPause() {
        val b = WanderBrain(Random(3))
        b.reset(100.0, 300.0)
        var gazed = false
        repeat(60 * 40) {
            b.step(1 / 60.0, 0.0, 800.0, 100.0, 1900.0, 110.0)
            if (b.paused && b.gazeX != null) gazed = true
            if (!b.paused) assertTrue(b.gazeX == null)
        }
        assertTrue(gazed)
    }
}
