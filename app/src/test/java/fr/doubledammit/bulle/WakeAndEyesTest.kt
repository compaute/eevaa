package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.WakeWord
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.fluid.EyeSprites
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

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
        assertEquals(EyeSprites.WIDE, EyeSprites.forState(BubbleMode.LISTENING, Expression.NEUTRAL, 1.0, alert = false))
        assertEquals(EyeSprites.HAPPY, EyeSprites.forState(BubbleMode.SPEAKING, Expression.NEUTRAL, 1.0, alert = false))
        assertEquals(EyeSprites.ERROR, EyeSprites.forState(BubbleMode.SPEAKING, Expression.NEUTRAL, 1.0, alert = true))
        assertEquals(EyeSprites.CLOSED, EyeSprites.forState(BubbleMode.IDLE, Expression.NEUTRAL, 0.1, alert = false))
        assertEquals(EyeSprites.SOFT, EyeSprites.forState(BubbleMode.WANDERING, Expression.NEUTRAL, 1.0, alert = false))
    }

    @Test
    fun pupillesQuiSuiventLeRegard() {
        val grid = Array(EyeSprites.SOFT.size) { EyeSprites.SOFT[it].toCharArray() }
        fun pupil() = grid.flatMapIndexed { r, row -> row.indices.filter { row[it] == 'o' || row[it] == '+' }.map { r to it } }
        val before = pupil()
        EyeSprites.shiftPupils(grid, 1, 0)
        assertEquals(before.map { (r, k) -> r to k + 1 }, pupil())
        assertEquals('+', grid[3][3])
        // Un déplacement qui sortirait du blanc de l'œil est ignoré.
        val after = pupil()
        EyeSprites.shiftPupils(grid, 0, -3)
        assertEquals(after, pupil())
    }

}
