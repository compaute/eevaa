package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.WakeWord
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.fluid.EyeGeometry
import fr.doubledammit.bulle.fluid.EyeLook
import fr.doubledammit.bulle.fluid.EyeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class WakeAndEyesTest {
    @Test
    fun motDActivation() {
        assertEquals("lance YouTube", WakeWord.after("Bulle, lance YouTube"))
        assertEquals("", WakeWord.after("bulle"))
        assertEquals("quelle heure est-il", WakeWord.after("hé Bulle quelle heure est-il"))
        assertEquals("ouvre Chrome", WakeWord.after("Boule ouvre Chrome"))
        assertNull(WakeWord.after("je regarde une vidéo"))
        assertNotNull(WakeWord.find("Hey BULLE"))
        assertNull(WakeWord.find("bullet points"))
    }

    @Test
    fun expressionsDesYeux() {
        assertEquals(EyeStyle.WIDE, EyeLook.forState(BubbleMode.LISTENING, Expression.NEUTRAL, 1.0, alert = false))
        // Parole neutre : yeux doux ouverts (la bouche parle) ; ^^ réservé à la joie.
        assertEquals(EyeStyle.SOFT, EyeLook.forState(BubbleMode.SPEAKING, Expression.NEUTRAL, 1.0, alert = false))
        assertEquals(EyeStyle.HAPPY, EyeLook.forState(BubbleMode.SPEAKING, Expression.HAPPY, 1.0, alert = false))
        assertEquals(EyeStyle.ERROR, EyeLook.forState(BubbleMode.SPEAKING, Expression.NEUTRAL, 1.0, alert = true))
        assertEquals(EyeStyle.CLOSED, EyeLook.forState(BubbleMode.IDLE, Expression.NEUTRAL, 0.1, alert = false))
        assertEquals(EyeStyle.SOFT, EyeLook.forState(BubbleMode.WANDERING, Expression.NEUTRAL, 1.0, alert = false))
    }

    @Test
    fun pupillesQuiSuiventLeRegard() {
        val center = EyeLook.build(EyeStyle.SOFT, 0.0, 0.0, 0.0, 1, side = -1)
        val right = EyeLook.build(EyeStyle.SOFT, 0.0, 1.0, 0.0, 1, side = -1)
        val up = EyeLook.build(EyeStyle.SOFT, 0.0, 0.0, -1.0, 1, side = -1)
        assertTrue(right.pupilX > center.pupilX + 0.2)
        assertTrue(up.pupilY < center.pupilY - 0.2)
        // Même au bout du regard, la pupille ne sort jamais du blanc de l'œil.
        for (style in listOf(EyeStyle.SOFT, EyeStyle.WIDE, EyeStyle.INTENT, EyeStyle.CURIOUS, EyeStyle.THINK, EyeStyle.FOCUS, EyeStyle.SAD, EyeStyle.SIDE, EyeStyle.SMIRK)) {
            for (lx in listOf(-1.0, 1.0)) for (ly in listOf(-1.0, 1.0)) {
                for (side in listOf(-1, 1)) {
                val e = EyeLook.build(style, 0.0, lx, ly, if (lx > 0) 1 else -1, side)
                for (k in 0 until 36) {
                    val a = k * 2 * PI / 36
                    val x = e.pupilX + cos(a) * e.pupilR
                    val y = e.pupilY + sin(a) * e.pupilR
                    assertTrue("$style ($lx, $ly)", (x / e.rx) * (x / e.rx) + (y / e.ry) * (y / e.ry) <= 1.0 + 1e-9)
                }
                }
            }
        }
    }

    @Test
    fun clignementContinuDesPaupieres() {
        val g = EyeGeometry()
        val areas = listOf(0.0, 0.5, 0.9).map { c ->
            val e = EyeLook.build(EyeStyle.SOFT, c, 0.0, 0.0, 1, side = 1)
            g.white(e)
            g.area()
        }
        // Ouvert : l'ellipse entière ; puis le blanc visible se réduit à mesure que les paupières se rejoignent.
        val open = EyeLook.build(EyeStyle.SOFT, 0.0, 0.0, 0.0, 1, side = 1)
        assertEquals(PI * open.rx * open.ry, areas[0], 0.05)
        assertTrue(areas[1] < areas[0] * 0.75 && areas[2] < areas[1] * 0.5)
        assertTrue(EyeLook.build(EyeStyle.SOFT, 1.0, 0.0, 0.0, 1, side = 1).closed)
    }

}
