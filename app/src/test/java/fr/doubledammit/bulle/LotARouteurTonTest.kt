package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Intensity
import fr.doubledammit.bulle.core.Liveliness
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.FluidSwarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class LotARouteurTonTest {
    private fun live(text: String) = CommandParser.parse(text) as? Command.SetLiveliness

    @Test
    fun routeurLocalExpressivite() {
        assertEquals(true, live("Mode discret")?.discreet)
        assertEquals(true, live("sois discrète")?.discreet)
        assertEquals(Intensity.CALM, live("calme-toi")?.intensity)
        assertEquals(Intensity.HYPER, live("lâche-toi !")?.intensity)
        assertEquals(false, live("reviens à la normale")?.discreet)
        assertEquals(Intensity.STANDARD, live("fin du mode discret")?.intensity)
        assertEquals(false, live("arrête de me taquiner")?.teasing)
        assertEquals(true, live("tu peux me taquiner")?.teasing)
        // Les postures et les questions ne sont pas captées.
        assertTrue(CommandParser.parse("reviens au centre") is Command.SetPosture)
        assertTrue(CommandParser.parse("pourquoi le ciel est bleu ?") is Command.Ask)
    }

    @Test
    fun protocoleDeTon() {
        assertEquals(Expression.TEASING, MessageParser.tone("TON: RANJOUER_TAQUIN\nhihi"))
        assertEquals(Expression.FOCUSED, MessageParser.tone("TON: TECHNICAL_FOCUS\nx"))
        assertEquals(Expression.HAPPY, MessageParser.tone("TON: ENTHUSIASTIC\nx"))
        assertEquals(Expression.UNSURE, MessageParser.tone("TON: perplexe_triste\nx"))
        assertEquals(Expression.ALERT, MessageParser.tone("TON: alerte\nAttention !"))
        assertEquals("RANJOUER_TAQUIN", Expression.TEASING.protocolName)
        assertEquals("ALERT_ERROR", Expression.ALERT.protocolName)
        assertEquals(Expression.entries.size, Expression.entries.map { it.protocolName }.toSet().size)
    }

    @Test
    fun modeDiscretEtIntensite() {
        val d = Liveliness(discreet = true)
        assertFalse(d.wanderAllowed)
        assertFalse(d.spontaneousPeeks)
        assertEquals(Expression.NEUTRAL, d.filter(Expression.TEASING))
        assertEquals(Expression.NEUTRAL, Liveliness(teasingEyes = false).filter(Expression.TEASING))
        assertEquals(Expression.TEASING, Liveliness().filter(Expression.TEASING))
        assertTrue(Liveliness(Intensity.HYPER).factor > Liveliness().factor && Liveliness().factor > Liveliness(Intensity.CALM).factor)
        assertEquals(Intensity.HYPER, Intensity.STANDARD.next())
        assertEquals(Intensity.CALM, Intensity.HYPER.next())
    }

    @Test
    fun intensiteVisibleDansLeFluide() {
        fun glanceActivity(factor: Double): Double {
            val s = FluidSwarm(30.0, intro = false, rng = Random(4))
            var moved = 0.0
            var last = 0.0
            var t = 0.0
            while (t < 30.0) {
                s.update(1.0 / 60, Visuals(BubbleMode.IDLE, liveliness = factor))
                moved += abs(s.life.glanceX - last)
                last = s.life.glanceX
                t += 1.0 / 60
            }
            return moved
        }
        assertTrue("discret : beaucoup moins de coups d'œil", glanceActivity(0.3) < glanceActivity(1.45))
    }
}
