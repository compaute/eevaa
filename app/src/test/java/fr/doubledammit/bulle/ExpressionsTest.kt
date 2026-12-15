package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.ai.ToneDetector
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.EyeLook
import fr.doubledammit.bulle.fluid.EyeStyle
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.LiquidTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ExpressionsTest {
    private val dt = 1.0 / 60

    private fun simulate(s: FluidSwarm, v: Visuals, seconds: Double) {
        var t = 0.0
        while (t < seconds) {
            s.update(dt, v)
            t += dt
        }
    }

    private fun settled() = FluidSwarm(30.0, intro = false, rng = Random(5)).also { simulate(it, Visuals(BubbleMode.IDLE), 1.0) }

    @Test
    fun tonDesReponses() {
        assertEquals(Expression.UNSURE, ToneDetector.detect("Désolé, je ne sais pas qui a gagné."))
        assertEquals(Expression.UNSURE, ToneDetector.detect("Je ne trouve pas l'appli « Zorg » sur ce téléphone."))
        assertEquals(Expression.UNSURE, ToneDetector.detect("Gemini : HTTP 500", isError = true))
        assertEquals(Expression.FOCUSED, ToneDetector.detect("Voici :\n```kotlin\nval x = 1\n```"))
        assertEquals(Expression.FOCUSED, ToneDetector.detect("Cette fonction appelle l'API avec un paramètre."))
        assertEquals(Expression.HAPPY, ToneDetector.detect("Super, c'est fait !"))
        assertEquals(Expression.CURIOUS, ToneDetector.detect("Tu veux que je te le lise ?"))
        assertEquals(Expression.NEUTRAL, ToneDetector.detect("Paris est la capitale de la France."))
    }

    @Test
    fun zoneEstimeeParLaVision() {
        val reply = "C'est le bouton Envoyer.\nZONE: 700, 880, 950, 940\nRECHERCHE: bouton envoyer"
        val z = MessageParser.zone(reply)!!
        assertEquals(0.70, z.left, 1e-9)
        assertEquals(0.88, z.top, 1e-9)
        assertEquals(0.95, z.right, 1e-9)
        assertEquals(0.94, z.bottom, 1e-9)
        assertTrue("ZONE masquée à l'affichage", !MessageParser.withoutSearchLine(reply).contains("ZONE"))
        assertEquals("bouton envoyer", MessageParser.searchQuery(reply))
        assertNull(MessageParser.zone("Rien de précis.\nZONE: aucune\nRECHERCHE: x"))
        assertTrue(!MessageParser.withoutSearchLine("a\nZONE: aucune").contains("ZONE"))
        assertNull("tout l'écran n'est pas une cible", MessageParser.zone("ZONE: 0,0,1000,1000"))
        // Coordonnées inversées et cible minuscule : remises dans l'ordre et agrandies.
        val tiny = MessageParser.zone("ZONE: 510;300;500;305")!!
        assertTrue(tiny.width >= 0.059 && tiny.height >= 0.059)
        assertTrue(tiny.left < 0.505 && tiny.right > 0.505)
    }

    @Test
    fun regardSelonExpression() {
        assertEquals(EyeStyle.SAD, EyeLook.forState(BubbleMode.SPEAKING, Expression.UNSURE, 1.0, alert = false))
        assertEquals(EyeStyle.FOCUS, EyeLook.forState(BubbleMode.SPEAKING, Expression.FOCUSED, 1.0, alert = false))
        assertEquals(EyeStyle.CURIOUS, EyeLook.forState(BubbleMode.IDLE, Expression.CURIOUS, 1.0, alert = false))
        // Une vraie erreur garde l'alerte, même perplexe.
        assertEquals(EyeStyle.ERROR, EyeLook.forState(BubbleMode.SPEAKING, Expression.UNSURE, 1.0, alert = true))
        // Perplexe : sourcils inquiets (bout intérieur relevé), grands iris mouillés et bas, larme ;
        // concentré : paupière néon à mi-hauteur, sourcils froncés vers le centre.
        val sad = EyeLook.build(EyeStyle.SAD, 0.0, 0.0, 0.0, 1, side = -1)
        val soft = EyeLook.build(EyeStyle.SOFT, 0.0, 0.0, 0.0, 1, side = -1)
        assertTrue(sad.brow && sad.browInner > sad.browOuter + 0.5 && sad.pupilR > soft.pupilR && sad.pupilY > 0 && sad.tear)
        val focus = EyeLook.build(EyeStyle.FOCUS, 0.0, 0.0, 0.0, 1, side = 1)
        assertTrue(focus.neonLid && focus.upperY > -focus.ry * 0.5 && focus.browInner < focus.browOuter - 0.3)
    }

    @Test
    fun perplexeLaMasseSAffaisseEtDesGouttesCoulent() {
        val neutral = settled().also { simulate(it, Visuals(BubbleMode.SPEAKING), 2.0) }
        val unsure = settled().also { simulate(it, Visuals(BubbleMode.SPEAKING, expression = Expression.UNSURE), 2.0) }
        assertTrue(unsure.sag > 0.9)
        assertTrue("yeux plus bas", unsure.eyeCenterY > neutral.eyeCenterY + 1)
        assertTrue("gouttes qui coulent", unsure.droplets.any { it.gravity > 0 && it.vy > 0 })
        assertTrue("regard vers le bas", unsure.lookY > 0.5)
    }

    @Test
    fun enthousiasteRebondEtTouchesOrange() {
        val s = settled()
        simulate(s, Visuals(BubbleMode.SPEAKING, expression = Expression.HAPPY), 1.5)
        assertTrue(s.bounce > 0.9)
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var orange = false
        var t = 0.0
        while (t < 1.0) {
            s.update(dt, Visuals(BubbleMode.SPEAKING, expression = Expression.HAPPY))
            minY = minOf(minY, s.eyeCenterY)
            maxY = maxOf(maxY, s.eyeCenterY)
            if (s.droplets.any { it.tone == LiquidTone.ORANGE }) orange = true
            t += dt
        }
        assertTrue("rebond visible", maxY - minY > 1.5)
        assertTrue("touches orange (ondes enthousiastes)", orange)
    }

    @Test
    fun ecouteCurieuseEtInclinee() {
        val s = settled()
        simulate(s, Visuals(BubbleMode.LISTENING), 1.5)
        assertEquals(Expression.CURIOUS, s.expression)
        assertTrue(s.tilt > 0.9)
    }

    @Test
    fun concentreMouvementPose() {
        val s = settled()
        simulate(s, Visuals(BubbleMode.SPEAKING, expression = Expression.FOCUSED), 1.5)
        assertTrue(s.focus > 0.9)
        assertEquals(0.0, s.bounce, 0.05)
    }

    @Test
    fun teteQuiDepasseClinDOeilEtRegardImpose() {
        val s = settled()
        var winked = false
        var t = 0.0
        while (t < 10.0) {
            s.update(dt, Visuals(BubbleMode.LISTENING, peeking = true, gazeX = -1.0, gazeY = 0.0))
            if (s.winking) winked = true
            t += dt
        }
        assertTrue("clin d'œil", winked)
        assertTrue("regarde vers le centre de l'écran", s.lookX < -0.8)
        simulate(s, Visuals(BubbleMode.IDLE), 1.0)
        assertTrue(!s.winking)
    }
}
