package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Zone
import fr.doubledammit.bulle.fluid.Agglutination
import fr.doubledammit.bulle.fluid.DockSliver
import fr.doubledammit.bulle.fluid.EyeGeometry
import fr.doubledammit.bulle.fluid.EyeLook
import fr.doubledammit.bulle.fluid.EyeStyle
import fr.doubledammit.bulle.fluid.LiquidContour
import fr.doubledammit.bulle.fluid.LiquidTone
import fr.doubledammit.bulle.fluid.ScalarField
import fr.doubledammit.bulle.system.EdgeLife
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** Rendu liquide pur : silhouette continue, yeux vectoriels, goutte de bord, liseré d'agglutination. */
class RenduLiquideTest {
    /** Somme de métaballes r² / d² (même forme que le champ de la masse). */
    private class Balls(vararg val balls: Triple<Double, Double, Double>) : ScalarField {
        override fun value(x: Double, y: Double): Double {
            var f = 0.0
            for ((bx, by, r) in balls) {
                val dx = x - bx
                val dy = y - by
                f += r * r / (dx * dx + dy * dy + 1e-3)
            }
            return f
        }
    }

    private fun contour(field: ScalarField, half: Double, step: Double, iso: Double = 1.0) =
        LiquidContour().apply {
            sample(field, -half, -half, half, half, step)
            extract(iso)
        }

    @Test
    fun goutteUniqueSilhouetteRondeEtFermee() {
        val c = contour(Balls(Triple(3.0, -2.0, 20.0)), 40.0, 3.0)
        assertEquals(1, c.loopCount)
        assertEquals(PI * 400, c.area(), PI * 400 * 0.02)
        // Les points sont sur le cercle (interpolation le long des arêtes), sans marches d'escalier.
        for (i in 0 until c.pointCount) assertEquals(20.0, hypot(c.x(i) - 3.0, c.y(i) + 2.0), 0.35)
    }

    @Test
    fun deuxGouttesSeparentPuisFusionnentAvecUnGoulot() {
        val apart = contour(Balls(Triple(-30.0, 0.0, 10.0), Triple(30.0, 0.0, 10.0)), 50.0, 2.0)
        assertEquals("deux gouttes distinctes", 2, apart.loopCount)
        val merged = contour(Balls(Triple(-11.0, 0.0, 10.0), Triple(11.0, 0.0, 10.0)), 50.0, 2.0)
        assertEquals("une seule masse après la fusion", 1, merged.loopCount)
        // Goulot : la masse est plus mince entre les deux gouttes qu'au droit de chacune.
        fun thickness(c: LiquidContour, x: Double): Double {
            var top = 0.0
            var bottom = 0.0
            for (i in 0 until c.pointCount) if (abs(c.x(i) - x) < 1.5) {
                top = minOf(top, c.y(i).toDouble())
                bottom = maxOf(bottom, c.y(i).toDouble())
            }
            return bottom - top
        }
        assertTrue(thickness(merged, 0.0) < thickness(merged, 11.0) * 0.9)
    }

    @Test
    fun boucleFermeeMemeQuandLeFluideDebordeDeLaZone() {
        val c = contour(Balls(Triple(0.0, 0.0, 30.0)), 20.0, 2.5)
        assertEquals(1, c.loopCount)
        assertTrue(c.maxX() <= 20.0 + 2.5 + 1e-6 && c.minX() >= -20.0 - 2.5 - 1e-6)
    }

    @Test
    fun grilleCaleeSurLePasSansScintillement() {
        val field = Balls(Triple(1.3, 0.7, 12.0), Triple(9.0, 4.0, 7.0))
        val a = LiquidContour().apply { sample(field, -40.0, -40.0, 40.0, 40.0, 2.0); extract(1.0) }
        val b = LiquidContour().apply { sample(field, -40.7, -40.3, 40.3, 40.6, 2.0); extract(1.0) }
        assertEquals((0 until a.pointCount).map { a.x(it) to a.y(it) }, (0 until b.pointCount).map { b.x(it) to b.y(it) })
    }

    @Test
    fun plusieursSeuilsSurLeMemeEchantillonnage() {
        val c = LiquidContour()
        c.sample(Balls(Triple(0.0, 0.0, 15.0)), -40.0, -40.0, 40.0, 40.0, 2.0)
        c.extract(0.55)
        val halo = c.area()
        c.extract(1.0)
        val body = c.area()
        c.extract(2.3)
        val core = c.area()
        assertTrue("halo plus large que le corps, noyau plus petit", halo > body && body > core)
        assertEquals(PI * 225, body, PI * 225 * 0.03)
    }

    @Test
    fun geometrieDeLOeilDecoupeeParLesPaupieres() {
        val g = EyeGeometry()
        val soft = EyeLook.build(EyeStyle.SOFT, 0.0, 0.0, 0.0, 1, side = 1)
        g.white(soft)
        assertEquals(PI * soft.rx * soft.ry, g.area(), 0.05)
        val focus = EyeLook.build(EyeStyle.FOCUS, 0.0, 0.0, 0.0, 1, side = 1)
        g.white(focus)
        val lidded = g.area()
        assertTrue("paupière à mi-hauteur", lidded < PI * focus.rx * focus.ry * 0.85 && lidded > PI * focus.rx * focus.ry * 0.5)
        // Tous les points du blanc visible sont sous la paupière haute.
        for (i in 0 until g.count) assertTrue(g.ys[i] >= focus.upperY + focus.upperSlope * g.xs[i] - 1e-9)
        // Pupille cachée en partie par la paupière quand elle regarde en haut.
        val up = EyeLook.build(EyeStyle.FOCUS, 0.0, 0.0, -1.0, 1, side = 1)
        g.pupil(up)
        assertTrue(g.area() < PI * up.pupilR * up.pupilR * 0.99)
    }

    @Test
    fun perplexeCoinExterieurPlusBas() {
        for (side in listOf(-1, 1)) {
            val e = EyeLook.build(EyeStyle.SAD, 0.0, 0.0, 0.0, 1, side)
            val outer = e.upperY + e.upperSlope * side * e.rx
            val inner = e.upperY - e.upperSlope * side * e.rx
            assertTrue("œil $side", outer > inner)
        }
    }

    @Test
    fun goutteAplatieContreLeBord() {
        val e = EdgeLife(Random(1))
        val mid = DockSliver.thickness(0.0, 0.0, e)
        assertTrue("épaisse au milieu, effilée aux bouts", mid > DockSliver.thickness(0.95, 0.0, e) * 2)
        assertEquals(0.0, DockSliver.thickness(1.0, 0.0, e), 1e-9)
        for (k in -10..10) assertTrue(DockSliver.thickness(k / 10.0, 1.3, e) in 0.0..DockSliver.MAX_THICKNESS)
        assertEquals(LiquidTone.ENERGY, DockSliver.tone(false, e))
        // Toucher : elle s'épaissit et s'illumine.
        e.touched()
        assertTrue(DockSliver.thickness(0.0, 0.0, e) > mid + 0.1)
        assertTrue(DockSliver.pulse(0.0, e) > 0.9)
    }

    /** Position moyenne de la matière le long du bord (-1 en haut … 1 en bas). */
    private fun dockCentroid(time: Double, edge: EdgeLife): Double {
        var sum = 0.0
        var weight = 0.0
        for (i in -50..50) {
            val u = i / 50.0
            val w = DockSliver.thickness(u, time, edge)
            sum += u * w
            weight += w
        }
        return sum / weight
    }

    @Test
    fun notificationBouderieEtAlerteSurLeBord() {
        val e = EdgeLife(Random(2))
        e.step(0.5, docked = true, idleSec = 0.0, spontaneousPeeks = false)
        e.notifyReady()
        e.step(0.6, docked = true, idleSec = 0.0, spontaneousPeeks = false)
        val at = DockSliver.notifyAt(e)!!
        assertEquals(0.2, at, 0.01)
        val quiet = EdgeLife(Random(2))
        assertTrue(
            "renflement orange à la position de la notification",
            DockSliver.thickness(0.2, e.time, e) > DockSliver.thickness(0.2, e.time, quiet) + 0.15,
        )
        // Bouderie : teinte violette et goutte affaissée vers le bas.
        val s = EdgeLife(Random(3))
        assertTrue(dockCentroid(0.4, s) < 0.05)
        s.sulkFor()
        assertEquals(LiquidTone.VIOLET, DockSliver.tone(false, s))
        assertTrue("la goutte s'affaisse", dockCentroid(0.4, s) > 0.06)
        s.alarm()
        assertEquals(LiquidTone.ALERT, DockSliver.tone(false, s))
        assertEquals(LiquidTone.ALERT, DockSliver.tone(true, EdgeLife(Random(4))))
    }

    @Test
    fun lisereLiquideAccrocheALaZone() {
        val a = Agglutination(Random(1))
        a.reset(1080.0, 2400.0)
        a.sinkX = 900.0
        a.sinkY = 2000.0
        repeat(30) { a.step(1.0 / 60) }
        assertEquals(0.0, a.cling, 1e-9)
        a.focus(Zone(100.0, 300.0, 700.0, 500.0))
        repeat(12) { a.step(1.0 / 60) }
        assertTrue("se forme pendant la convergence", a.cling in 0.1..0.5)
        repeat(60) { a.step(1.0 / 60) }
        assertEquals("plein pendant la lecture", 1.0, a.cling, 1e-9)
        repeat(110) { a.step(1.0 / 60) }
        assertTrue("se défait au redéploiement", a.cling < 0.9)
        val (x, y) = Agglutination.perimeter(Zone(0.0, 0.0, 100.0, 50.0), 0.5)
        assertEquals(100.0, x, 1e-9)
        assertEquals(50.0, y, 1e-9)
    }

    /** Visage d'un état : styles des deux yeux, forme de bouche, bouche ouverte ou non, sourcils. */
    private fun face(v: fr.doubledammit.bulle.core.Visuals): List<Any> {
        val s = fr.doubledammit.bulle.fluid.FluidSwarm(30.0, intro = false, rng = Random(9))
        repeat(60) { s.update(1.0 / 60, fr.doubledammit.bulle.core.Visuals(fr.doubledammit.bulle.core.BubbleMode.IDLE)) }
        repeat(90) { s.update(1.0 / 60, v) }
        val l = EyeLook.shape(s, -1)
        val r = EyeLook.shape(s, 1)
        val m = EyeLook.mouth(s)
        return listOf(EyeLook.styleOf(s, -1), EyeLook.styleOf(s, 1), m.kind, m.open > 0.1, Math.round(l.browInner * 4), Math.round(r.browOuter * 4))
    }

    @Test
    fun expressionsBienDistinctes() {
        val mode = fr.doubledammit.bulle.core.BubbleMode.SPEAKING
        fun v(e: fr.doubledammit.bulle.core.Expression, m: fr.doubledammit.bulle.core.BubbleMode = mode, heat: Double = 0.0) =
            fr.doubledammit.bulle.core.Visuals(m, heat = heat, expression = e)
        val states = mapOf(
            "repos" to v(fr.doubledammit.bulle.core.Expression.NEUTRAL, fr.doubledammit.bulle.core.BubbleMode.IDLE),
            "écoute" to v(fr.doubledammit.bulle.core.Expression.NEUTRAL, fr.doubledammit.bulle.core.BubbleMode.LISTENING),
            "réflexion" to v(fr.doubledammit.bulle.core.Expression.NEUTRAL, fr.doubledammit.bulle.core.BubbleMode.THINKING),
            "parle" to v(fr.doubledammit.bulle.core.Expression.NEUTRAL),
            "joyeuse" to v(fr.doubledammit.bulle.core.Expression.HAPPY),
            "perplexe" to v(fr.doubledammit.bulle.core.Expression.UNSURE),
            "concentrée" to v(fr.doubledammit.bulle.core.Expression.FOCUSED),
            "taquine" to v(fr.doubledammit.bulle.core.Expression.TEASING),
            "je te regarde" to v(fr.doubledammit.bulle.core.Expression.INTENT),
            "curieuse" to v(fr.doubledammit.bulle.core.Expression.CURIOUS, fr.doubledammit.bulle.core.BubbleMode.IDLE),
            "erreur" to v(fr.doubledammit.bulle.core.Expression.ALERT, heat = 1.0),
        )
        val faces = states.mapValues { face(it.value) }
        // Deux états ne donnent jamais le même visage (yeux, bouche, sourcils).
        val seen = HashMap<List<Any>, String>()
        for ((name, f) in faces) {
            val other = seen.put(f, name)
            assertTrue("$name ressemble à $other : $f", other == null)
        }
        // Et chaque expression marquée a sa propre bouche.
        val mouths = listOf("écoute", "réflexion", "joyeuse", "perplexe", "taquine", "erreur").map { faces.getValue(it)[2] }
        assertEquals(mouths.size, mouths.toSet().size)
    }

    @Test
    fun boucheQuiBougeQuandElleParle() {
        val s = fr.doubledammit.bulle.fluid.FluidSwarm(30.0, intro = false, rng = Random(4))
        var lo = 1.0
        var hi = 0.0
        repeat(120) {
            s.update(1.0 / 60, fr.doubledammit.bulle.core.Visuals(fr.doubledammit.bulle.core.BubbleMode.SPEAKING))
            val m = EyeLook.mouth(s)
            lo = minOf(lo, m.open)
            hi = maxOf(hi, m.open)
        }
        assertTrue("la bouche s'ouvre et se ferme en parlant", hi - lo > 0.4)
        repeat(60) { s.update(1.0 / 60, fr.doubledammit.bulle.core.Visuals(fr.doubledammit.bulle.core.BubbleMode.IDLE)) }
        assertEquals("bouche fermée au repos", 0.0, EyeLook.mouth(s).open, 1e-9)
    }

    @Test
    fun melangeDeCouleursDeLaPalette() {
        assertEquals(Palette.NEON_GREEN, Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, 0.0))
        assertEquals(Palette.ORANGE, Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, 1.0))
        val mid = Palette.mix(0xFF000000.toInt(), 0x00FFFFFF, 0.5)
        assertEquals(0x80, (mid ushr 24) and 0xFF)
        assertEquals(0x80, (mid shr 16) and 0xFF)
    }
}
