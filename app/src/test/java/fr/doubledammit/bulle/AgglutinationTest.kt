package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.Zone
import fr.doubledammit.bulle.fluid.Agglutination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class AgglutinationTest {
    private val dt = 1.0 / 60

    private fun run(a: Agglutination, seconds: Double) {
        var t = 0.0
        while (t < seconds) {
            a.step(dt)
            t += dt
        }
    }

    private fun fresh() = Agglutination(Random(3)).apply {
        cell = 12.0
        reset(1080.0, 2400.0)
        sinkX = 900.0
        sinkY = 600.0
    }

    @Test
    fun gouttelettesAspireesVersLaMassePendantLeScan() {
        val a = fresh()
        run(a, 1.5)
        assertTrue(a.grains.size > 20)
        // Les gouttelettes se rapprochent de la masse : vitesse moyenne orientée vers elle.
        val toward = a.grains.count { (it.vx * (a.sinkX - it.x) + it.vy * (a.sinkY - it.y)) > 0 }
        assertTrue(toward > a.grains.size * 0.7)
    }

    @Test
    fun agglutinationSurLaZonePuisRedeploiement() {
        val a = fresh()
        run(a, 1.0)
        val zone = Zone(100.0, 1500.0, 600.0, 1700.0)
        a.focus(zone)
        run(a, Agglutination.GATHER_S + 0.6)
        assertEquals(Agglutination.Phase.HOLD, a.phase)
        // Les coins encadrent la zone.
        assertEquals(zone.left, a.frame.left, 2.0)
        assertEquals(zone.bottom, a.frame.bottom, 2.0)
        val near = a.grains.count {
            it.x in zone.left - 80..zone.right + 80 && it.y in zone.top - 80..zone.bottom + 80
        }
        assertTrue("gouttelettes agglutinées sur la cible ($near/${a.grains.size})", near > a.grains.size * 0.8)
        run(a, Agglutination.HOLD_S + Agglutination.RELEASE_S + 0.2)
        assertEquals(Agglutination.Phase.DONE, a.phase)
        assertTrue(a.grains.isEmpty())
    }

    @Test
    fun sansZoneConvergenceAutourDuTas() {
        val a = fresh()
        run(a, 0.8)
        a.focus(null)
        run(a, Agglutination.GATHER_S + 0.5)
        val mean = a.grains.map { hypot(it.x - a.sinkX, it.y - a.sinkY) }.average()
        assertTrue("anneau serré autour du tas ($mean)", mean < 150)
        run(a, 4.0)
        assertEquals(Agglutination.Phase.DONE, a.phase)
    }

    @Test
    fun liberationDirecte() {
        val a = fresh()
        run(a, 0.5)
        a.release()
        run(a, Agglutination.RELEASE_S + 0.1)
        assertEquals(Agglutination.Phase.DONE, a.phase)
    }
}
