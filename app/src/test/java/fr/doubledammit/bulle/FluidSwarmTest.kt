package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.PixelTone
import fr.doubledammit.bulle.fluid.SwarmFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FluidSwarmTest {
    private val idle = Visuals(BubbleMode.IDLE)
    private val dt = 1.0 / 60
    private val inside = listOf(PixelTone.CORE_DARK, PixelTone.CORE, PixelTone.CORE_LIGHT, PixelTone.ENERGY, PixelTone.ACCENT, PixelTone.ORANGE, PixelTone.ALERT)

    private fun simulate(s: FluidSwarm, v: Visuals, seconds: Double) {
        var t = 0.0
        while (t < seconds) {
            s.update(dt, v)
            t += dt
        }
    }

    private fun filled(f: SwarmFrame) = inside.sumOf { f.count(it) }

    private fun centroidX(f: SwarmFrame): Double {
        var sum = 0.0
        var n = 0
        for (t in inside) {
            val pts = f.pointsOf(t)
            for (i in pts.indices step 2) {
                sum += pts[i]
                n++
            }
        }
        return sum / n
    }

    private fun settled(seed: Int = 1) = FluidSwarm(30.0, intro = false, rng = Random(seed)).also { simulate(it, idle, 1.0) }

    @Test
    fun lancementGermeGerbeFlashPuisRepos() {
        val s = FluidSwarm(30.0, rng = Random(1))
        assertTrue(s.isIntroPlaying)
        simulate(s, idle, 0.1)
        assertTrue("germe minuscule", s.scale < 0.15)
        simulate(s, idle, 0.4)
        assertTrue("gerbe de pixels", s.pixels.size > 40)
        simulate(s, idle, 1.0)
        assertTrue("flash orange à la convergence", s.orangeMix > 0.3)
        simulate(s, idle, 0.6)
        assertFalse(s.isIntroPlaying)
        assertEquals(1.0, s.scale, 1e-9)
        assertTrue(filled(s.rasterize(66.0)) > 100)
    }

    @Test
    fun ecouteReactiveAvecRefluxLent() {
        val s = settled()
        simulate(s, Visuals(BubbleMode.LISTENING, audioLevel = 1.0), 0.2)
        assertTrue(s.level > 0.9)
        simulate(s, Visuals(BubbleMode.LISTENING, audioLevel = 0.0), 0.2)
        assertTrue("reflux calme", s.level > 0.3)
    }

    @Test
    fun ecouteExpanseEtOndes() {
        val quiet = settled().also { simulate(it, Visuals(BubbleMode.LISTENING, audioLevel = 0.0), 1.0) }
        val loud = settled().also { simulate(it, Visuals(BubbleMode.LISTENING, audioLevel = 1.0), 1.0) }
        assertTrue(filled(loud.rasterize(66.0)) > filled(quiet.rasterize(66.0)) * 1.2)
        val tones = loud.pixels.map { it.tone }.toSet()
        assertTrue(tones.containsAll(listOf(PixelTone.ENERGY, PixelTone.ORANGE)))
    }

    @Test
    fun reflexionVortexEtChauffe() {
        val s = settled()
        simulate(s, Visuals(BubbleMode.THINKING, heat = 1.0), 2.0)
        assertTrue(s.heat > 0.95)
        assertTrue(s.pixels.any { it.swirl != 0.0 })
        assertTrue(s.rasterize(66.0).count(PixelTone.ALERT) > 0)
    }

    @Test
    fun promenadeEtireLeTas() {
        val still = settled(4).also { simulate(it, idle, 1.0) }
        val moving = settled(4).also { simulate(it, Visuals(BubbleMode.WANDERING, motionX = 80.0), 1.0) }
        assertTrue(centroidX(moving.rasterize(66.0)) < centroidX(still.rasterize(66.0)) - 2)
    }

    @Test
    fun ecraseEnHautFormeUneNappe() {
        val s = settled()
        s.bandHalfWidth = 300.0
        simulate(s, Visuals(BubbleMode.SQUASHED), 2.0)
        assertTrue(s.squash > 0.95)
        val f = s.rasterize(300.0, 30.0)
        val xs = inside.flatMap { t -> f.pointsOf(t).filterIndexed { i, _ -> i % 2 == 0 } }
        assertTrue("la nappe couvre presque toute la largeur", xs.max() - xs.min() > 450)
    }

    @Test
    fun formeOrganiqueQuiChange() {
        val s = settled()
        val a = s.rasterize(66.0).pointsOf(PixelTone.ENERGY).toList()
        simulate(s, idle, 0.5)
        assertNotEquals(a, s.rasterize(66.0).pointsOf(PixelTone.ENERGY).toList())
    }

    @Test
    fun yeuxQuiClignentEtSuiventLeMouvement() {
        val s = settled()
        assertTrue(s.eyesVisible)
        var minOpen = 1.0
        var t = 0.0
        while (t < 8.0) {
            s.update(dt, idle)
            minOpen = minOf(minOpen, s.eyeOpen)
            t += dt
        }
        assertTrue("clignement", minOpen < 0.3)
        simulate(s, Visuals(BubbleMode.WANDERING, motionX = 80.0), 1.0)
        assertTrue("regarde vers la droite", s.lookX > 0.8)
        val intro = FluidSwarm(30.0, rng = Random(2))
        simulate(intro, idle, 0.2)
        assertFalse("pas d'yeux sur le germe", intro.eyesVisible)
    }

    @Test
    fun pixelsDetachesSeRefondent() {
        val s = settled()
        simulate(s, idle, 6.0)
        assertTrue(s.pixels.size < 20)
    }
}
