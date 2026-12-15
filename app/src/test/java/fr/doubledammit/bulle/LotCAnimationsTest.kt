package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.Anim
import fr.doubledammit.bulle.fluid.AnimationDirector
import fr.doubledammit.bulle.fluid.DirectorState
import fr.doubledammit.bulle.fluid.DisplayMode
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.FullScreenFx
import fr.doubledammit.bulle.fluid.FullStage
import fr.doubledammit.bulle.fluid.PostureKind
import fr.doubledammit.bulle.fluid.ScanStage
import fr.doubledammit.bulle.fluid.collapseScale
import fr.doubledammit.bulle.system.EdgeLife
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LotCAnimationsTest {
    @Test
    fun cinquanteAnimationsDeclarees() {
        assertEquals(50, Anim.entries.size)
        assertEquals((1..50).toList(), Anim.entries.map { it.id })
        assertEquals(20, Anim.entries.count { it.mode == DisplayMode.BUBBLE })
        assertEquals(15, Anim.entries.count { it.mode == DisplayMode.EDGE })
        assertEquals(15, Anim.entries.count { it.mode == DisplayMode.FULLSCREEN })
    }

    /** Pour chacune des 50 animations, un état réaliste qui la déclenche. */
    @Test
    fun toutesAccessibles() {
        val d = DirectorState()
        val docked = d.copy(posture = PostureKind.DOCKED)
        val full = d.copy(posture = PostureKind.FULLSCREEN, full = FullStage.ACTIVE)
        val scenarios = listOf(
            d, d.copy(introPlaying = true),
            d.copy(mode = BubbleMode.LISTENING, audioLevel = 0.6),
            d.copy(mode = BubbleMode.THINKING, heat = 1.0, heavy = true),
            d.copy(mode = BubbleMode.SPEAKING, lock = 1.0, expression = Expression.TEASING),
            d.copy(expression = Expression.HAPPY), d.copy(expression = Expression.UNSURE), d.copy(expression = Expression.FOCUSED),
            d.copy(posture = PostureKind.WANDER, moving = true), d.copy(posture = PostureKind.WANDER, wanderPaused = true, leaning = true),
            d.copy(posture = PostureKind.PINNED), d.copy(posture = PostureKind.SQUASHED), d.copy(visiting = true),
            d.copy(error = true), d.copy(dragging = true, dragFromEdge = true),
            docked, docked.copy(peeking = true), docked.copy(peeking = true, sneakPeek = true),
            docked.copy(edgeTouch = true, edgeVoice = true, edgeWatchBlink = true, edgeShiver = true, edgeSulk = true),
            docked.copy(edgeEnter = true, edgeNotify = true, edgeAlert = true, edgeSleep = true),
            d.copy(full = FullStage.OPENING), d.copy(scan = ScanStage.SCANNING), d.copy(scan = ScanStage.CONVERGING),
            d.copy(scan = ScanStage.FAILED), full.copy(mode = BubbleMode.LISTENING), full.copy(mode = BubbleMode.THINKING),
            full.copy(mode = BubbleMode.SPEAKING, expression = Expression.HAPPY, codeShown = true),
            full.copy(replyShown = true), d.copy(full = FullStage.TO_CORNER), d.copy(full = FullStage.TO_EDGE),
            d.copy(closing = true),
        )
        val reached = scenarios.flatMap { AnimationDirector.active(it) }.toSet()
        val missing = Anim.entries - reached
        assertTrue("animations jamais déclenchées : ${missing.map { it.id }}", missing.isEmpty())
    }

    @Test
    fun repliéSeulLeHaloEtPasLesAnimationsDeBulle() {
        val a = AnimationDirector.active(DirectorState(posture = PostureKind.DOCKED))
        assertTrue(Anim.EDGE_HALO in a)
        assertTrue(Anim.BREATH !in a && Anim.ORBIT !in a)
    }

    @Test
    fun vieDuBord() {
        val e = EdgeLife(Random(1))
        var peeked = false
        var t = 0.0
        while (t < 120.0) {
            e.step(0.05, docked = true, idleSec = t, spontaneousPeeks = true)
            if (e.peeking) peeked = true
            t += 0.05
        }
        assertTrue("coup d'œil en douce", peeked)
        assertTrue("sommeil profond après 3 min", e.sleep < 0.5)
        repeat(400) { e.step(0.05, docked = true, idleSec = 200.0, spontaneousPeeks = true) }
        assertTrue(e.sleep > 0.9)
        e.touched()
        assertEquals(0.0, e.sleep, 1e-9)
        assertTrue(e.touchGlow > 0.9)
        e.notifyReady()
        e.step(0.5, true, 0.0, false)
        assertNotNull(e.notify)
        e.step(0.6, true, 0.0, false)
        assertNull(e.notify)
        e.ignored(); e.sulkFor(); e.alarm(); e.flattened(); e.heard(0.8)
        assertTrue(e.shiver > 0 && e.sulk > 0 && e.alert > 0 && e.enter > 0 && e.voice > 0.7)
        var blinked = false
        repeat(200) { e.step(0.05, true, 10.0, false); if (e.watchBlink < 0.95) blinked = true }
        assertTrue("clignement de surveillance", blinked)
    }

    @Test
    fun pleinEcranOuvertureAmbianceRetraction() {
        val fx = FullScreenFx(Random(2))
        fx.open(540.0, 300.0, 1080.0, 2400.0)
        repeat(60) { fx.step(1.0 / 60, BubbleMode.IDLE, 0.0, Expression.NEUTRAL, false) }
        assertEquals(FullScreenFx.Phase.ACTIVE, fx.phase)
        assertTrue("les gouttelettes encadrent l'écran", fx.meanDistanceToTargets() < 60)
        repeat(30) { fx.step(1.0 / 60, BubbleMode.LISTENING, 1.0, Expression.NEUTRAL, false) }
        assertEquals(FullScreenFx.Tint.GREEN_ORANGE, fx.tint)
        repeat(30) { fx.step(1.0 / 60, BubbleMode.THINKING, 0.0, Expression.NEUTRAL, false) }
        assertTrue(fx.flowing && fx.flow > 0)
        repeat(30) { fx.step(1.0 / 60, BubbleMode.SPEAKING, 0.0, Expression.TEASING, false) }
        assertEquals(FullScreenFx.Tint.ORANGE_LIME, fx.tint)
        repeat(60) { fx.step(1.0 / 60, BubbleMode.IDLE, 0.0, Expression.NEUTRAL, true) }
        assertTrue("lecture calme", fx.reading && fx.intensity < 0.3)
        fx.alarm()
        fx.step(1.0 / 60, BubbleMode.IDLE, 0.0, Expression.NEUTRAL, true)
        assertEquals(FullScreenFx.Tint.RED, fx.tint)
        fx.close(1080.0, 1200.0)
        repeat(50) { fx.step(1.0 / 60, BubbleMode.IDLE, 0.0, Expression.NEUTRAL, false) }
        assertEquals(FullScreenFx.Phase.DONE, fx.phase)
        assertTrue("dernier reflet vert au bord", fx.flash > 0 && fx.flashX == 1080.0)
    }

    @Test
    fun fermetureEnTraitPuisPoint() {
        val (sx0, sy0, a0) = collapseScale(0.0)
        assertEquals(1.0, sx0, 1e-9); assertEquals(1.0, sy0, 1e-9); assertEquals(1.0, a0, 1e-9)
        val (sx1, sy1, _) = collapseScale(0.5)
        assertTrue("trait net", sy1 < 0.1 && sx1 > 1.0)
        val (sx2, _, a2) = collapseScale(1.0)
        assertTrue("point qui s'éteint", sx2 < 0.05 && a2 < 0.01)
    }

    @Test
    fun orbiteTraineeEtAncrage() {
        val s = FluidSwarm(30.0, intro = false, rng = Random(3))
        repeat(60) { s.update(1.0 / 60, Visuals(BubbleMode.IDLE)) }
        assertTrue("orbite de gouttelettes", s.orbiterCount >= 2)
        repeat(30) { s.update(1.0 / 60, Visuals(BubbleMode.WANDERING, motionX = 200.0)) }
        assertTrue("traînée derrière elle", s.droplets.count { it.vx == 0.0 && it.vy == 0.0 || it.x < 0 } > 0)
        val anchored = FluidSwarm(30.0, intro = false, rng = Random(3))
        repeat(240) { anchored.update(1.0 / 60, Visuals(BubbleMode.IDLE, anchored = true)) }
        assertTrue("ancrée : plus de frémissements", anchored.droplets.size <= 3)
    }

    @Test
    fun commandesPleinEcran() {
        assertEquals(Posture.FullScreen, (CommandParser.parse("plein écran") as Command.SetPosture).posture)
        assertEquals(Posture.FullScreen, (CommandParser.parse("mets-toi en grand") as Command.SetPosture).posture)
        assertEquals(Posture.Free, (CommandParser.parse("quitte le plein écran") as Command.SetPosture).posture)
        assertTrue(CommandParser.parse("analyse l'écran en plein écran") !is Command.SetPosture)
    }
}
