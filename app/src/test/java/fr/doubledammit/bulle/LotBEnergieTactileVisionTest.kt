package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.fluid.Agglutination
import fr.doubledammit.bulle.system.Box
import fr.doubledammit.bulle.system.PowerProfile
import fr.doubledammit.bulle.system.PowerProfile.Level
import fr.doubledammit.bulle.system.PowerProfile.State
import fr.doubledammit.bulle.system.touchBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LotBEnergieTactileVisionTest {
    @Test
    fun cadenceSelonLEtat() {
        assertEquals(Level.FULL, PowerProfile.level(State(BubbleMode.LISTENING, docked = true, idleMs = 999_999)))
        assertEquals(Level.FULL, PowerProfile.level(State(BubbleMode.THINKING)))
        assertEquals(Level.FULL, PowerProfile.level(State(BubbleMode.IDLE, scanning = true)))
        assertEquals(Level.FULL, PowerProfile.level(State(BubbleMode.IDLE, interacting = true, docked = true)))
        assertEquals(Level.FULL, PowerProfile.level(State(BubbleMode.IDLE, idleMs = 5_000)))
        assertEquals(Level.ECO, PowerProfile.level(State(BubbleMode.IDLE, docked = true)))
        assertEquals(Level.ECO, PowerProfile.level(State(BubbleMode.IDLE, staticPosture = true)))
        assertEquals(Level.ECO, PowerProfile.level(State(BubbleMode.IDLE, idleMs = PowerProfile.IDLE_ECO_MS)))
        assertEquals(Level.ECO, PowerProfile.level(State(BubbleMode.IDLE, discreet = true)))
        assertEquals(Level.SLEEP, PowerProfile.level(State(BubbleMode.IDLE, docked = true, idleMs = PowerProfile.DOCK_SLEEP_MS)))
        assertTrue(Level.FULL.fps > Level.ECO.fps && Level.ECO.fps > Level.SLEEP.fps)
    }

    @Test
    fun seuleLaMasseCapteLesGestes() {
        val size = 300
        val free = touchBox(Box(100, 200, size, size), size)
        assertTrue(free.w < size && free.h < size)
        assertEquals(100 + size / 2, free.centerX, 1)
        assertEquals(200 + size / 2, free.centerY, 1)
        val band = touchBox(Box(0, 0, 1080, 160), size)
        assertEquals(540, band.w)
        assertEquals(540, band.centerX)
        val dock = Box(1020, 600, 60, 240)
        assertEquals(dock, touchBox(dock, size))
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("$actual ≉ $expected", kotlin.math.abs(expected - actual) <= tolerance)

    @Test
    fun ondeRadarPendantLAnalyse() {
        val a = Agglutination(Random(1)).apply { cell = 12.0; reset(1080.0, 2400.0) }
        var t = 0.0
        var maxR = 0.0
        while (t < 1.5) {
            a.step(1.0 / 60)
            a.radar()?.let { maxR = maxOf(maxR, it.first) }
            t += 1.0 / 60
        }
        assertTrue("l'onde s'étend", maxR > 800)
        a.focus(null)
        assertNull("plus de radar une fois la cible trouvée", a.radar())
    }

    @Test
    fun ondeDEchecPuisFin() {
        val a = Agglutination(Random(2)).apply { cell = 12.0; reset(1080.0, 2400.0) }
        repeat(60) { a.step(1.0 / 60) }
        a.fail()
        assertEquals(Agglutination.Phase.FAIL, a.phase)
        assertNotNull(a.failProgress)
        repeat(30) { a.step(1.0 / 60) }
        assertTrue(a.failProgress in 0.4..0.8)
        repeat(30) { a.step(1.0 / 60) }
        assertEquals(Agglutination.Phase.DONE, a.phase)
        assertTrue(a.grains.isEmpty())
    }
}
