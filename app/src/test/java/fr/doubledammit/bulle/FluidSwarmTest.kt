package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.LiquidContour
import fr.doubledammit.bulle.fluid.LiquidTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.random.Random

class FluidSwarmTest {
    private val idle = Visuals(BubbleMode.IDLE)
    private val dt = 1.0 / 60

    private fun simulate(s: FluidSwarm, v: Visuals, seconds: Double) {
        var t = 0.0
        while (t < seconds) {
            s.update(dt, v)
            t += dt
        }
    }

    /** Silhouette liquide (courbe iso-1) de la masse dans une zone de demi-taille (halfW, halfH). */
    private fun outline(s: FluidSwarm, halfW: Double = 66.0, halfH: Double = halfW): LiquidContour =
        LiquidContour().apply {
            sample(s, -halfW, -halfH, halfW, halfH, s.sampleStep)
            extract(1.0)
        }

    private fun points(c: LiquidContour) = (0 until c.pointCount).map { c.x(it) to c.y(it) }

    private fun settled(seed: Int = 1) = FluidSwarm(30.0, intro = false, rng = Random(seed)).also { simulate(it, idle, 1.0) }

    @Test
    fun lancementGermeGerbeFlashPuisRepos() {
        val s = FluidSwarm(30.0, rng = Random(1))
        assertTrue(s.isIntroPlaying)
        simulate(s, idle, 0.1)
        assertTrue("germe minuscule", s.scale < 0.15)
        simulate(s, idle, 0.4)
        assertTrue("gerbe de gouttes", s.droplets.size > 40)
        simulate(s, idle, 1.0)
        assertTrue("flash orange à la convergence", s.orangeMix > 0.3)
        simulate(s, idle, 0.6)
        assertFalse(s.isIntroPlaying)
        assertEquals(1.0, s.scale, 1e-9)
        val body = outline(s)
        assertTrue("une masse liquide continue", body.area() > PI * 18 * 18)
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
        assertTrue(outline(loud, 90.0).area() > outline(quiet, 90.0).area() * 1.2)
        val tones = loud.droplets.map { it.tone }.toSet()
        assertTrue(tones.containsAll(listOf(LiquidTone.ENERGY, LiquidTone.ORANGE)))
        assertTrue("ondes concentriques à la surface", loud.ripples.isNotEmpty())
        assertEquals("liseré orangé à l'écoute", LiquidTone.ORANGE, loud.rimTone)
    }

    @Test
    fun reflexionVortexEtChauffe() {
        val s = settled()
        val restPhase = settled().also { simulate(it, idle, 2.0) }.flowPhase
        simulate(s, Visuals(BubbleMode.THINKING, heat = 1.0), 2.0)
        assertTrue(s.heat > 0.95)
        assertTrue(s.vortex > 0.9)
        assertTrue(s.droplets.any { it.swirl != 0.0 })
        assertEquals("liseré rouge en pleine chauffe", LiquidTone.ALERT, s.rimTone)
        assertTrue("les filaments d'énergie tournent plus vite", s.flowPhase > restPhase * 1.5)
    }

    @Test
    fun promenadeEtireLaMasse() {
        val still = settled(4).also { simulate(it, idle, 1.0) }
        val moving = settled(4).also { simulate(it, Visuals(BubbleMode.WANDERING, motionX = 80.0), 1.0) }
        assertTrue(outline(moving).centroidX() < outline(still).centroidX() - 2)
    }

    @Test
    fun ecraseEnHautFormeUneNappe() {
        val s = settled()
        s.bandHalfWidth = 300.0
        s.bandHalfHeight = 30.0
        simulate(s, Visuals(BubbleMode.SQUASHED), 2.0)
        assertTrue(s.squash > 0.95)
        val sheet = outline(s, 300.0, 30.0)
        assertTrue("la nappe couvre presque toute la largeur", sheet.maxX() - sheet.minX() > 450)
        assertTrue("collée au haut de l'écran", sheet.minY() <= -30.0)
        assertTrue("bord libre qui pend sans remplir la bande", sheet.maxY() < 30.0)
        assertTrue("les yeux sont dans l'épaisseur de la nappe", s.field(s.eyeCenterX, s.eyeCenterY) >= 1)
    }

    @Test
    fun formeOrganiqueQuiChange() {
        val s = settled()
        val a = points(outline(s))
        simulate(s, idle, 0.5)
        assertNotEquals(a, points(outline(s)))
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
    fun gouttesDetacheesSeRefondent() {
        val s = settled()
        simulate(s, idle, 6.0)
        assertTrue(s.droplets.size < 20)
    }

    @Test
    fun gouttesProchesSoulevantLaSurface() {
        // Une goutte rappelée près de la masse entre dans le champ : la surface se soulève vers elle.
        val s = settled(7)
        var seen = false
        var t = 0.0
        while (t < 6.0 && !seen) {
            s.update(dt, idle)
            if (s.mergeCount > 0) {
                val rad = s.radius * s.scale
                val near = s.droplets.filter { it.attraction > 0 && it.alpha > 0.05 }.minByOrNull { hypot(it.x, it.y) }
                if (near != null && hypot(near.x, near.y) < rad * 1.4) {
                    assertTrue(s.field(near.x, near.y) > 5)
                    seen = true
                }
            }
            t += dt
        }
        assertTrue("des gouttes viennent se refondre dans la surface", seen)
    }

    @Test
    fun pseudopodeVersLaZoneAnalysee() {
        val calm = settled(3).also { simulate(it, Visuals(BubbleMode.SPEAKING), 1.5) }
        val reaching = settled(3).also { simulate(it, Visuals(BubbleMode.SPEAKING, reachX = 0.9), 1.5) }
        assertTrue(hypot(reaching.reachX, reaching.reachY) > 0.8)
        // Le bras liquide s'étend vers la droite, bien au-delà de la masse au repos.
        assertTrue(outline(reaching, 100.0).maxX() > outline(calm, 100.0).maxX() + 10)
        // Puis il se résorbe quand la visite se termine.
        simulate(reaching, Visuals(BubbleMode.SPEAKING), 3.0)
        assertTrue(hypot(reaching.reachX, reaching.reachY) < 0.05)
    }

    @Test
    fun bornesDuChampContiennentLeFluide() {
        val s = settled()
        val b = DoubleArray(4)
        s.fieldBounds(0.55, b)
        val body = outline(s, 200.0)
        assertTrue(body.minX() >= b[0] && body.maxX() <= b[2] && body.minY() >= b[1] && body.maxY() <= b[3])
        // Hors des bornes, le champ reste sous le seuil.
        assertTrue(s.field(b[2] + 1, (b[1] + b[3]) / 2) < 0.55)
    }
}
