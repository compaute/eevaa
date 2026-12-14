package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.WakeWord
import fr.doubledammit.bulle.core.BubbleMode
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
        assertNull(WakeWord.after("je regarde une vidéo"))
        assertNotNull(WakeWord.find("Hey BULLE"))
        assertNull(WakeWord.find("bullet points"))
    }

    @Test
    fun expressionsDesYeux() {
        assertEquals(EyeSprites.WIDE, EyeSprites.forState(BubbleMode.LISTENING, 1.0, alert = false))
        assertEquals(EyeSprites.HAPPY, EyeSprites.forState(BubbleMode.SPEAKING, 1.0, alert = false))
        assertEquals(EyeSprites.ERROR, EyeSprites.forState(BubbleMode.SPEAKING, 1.0, alert = true))
        assertEquals(EyeSprites.CLOSED, EyeSprites.forState(BubbleMode.IDLE, 0.1, alert = false))
        assertEquals(EyeSprites.MISCHIEVOUS, EyeSprites.forState(BubbleMode.WANDERING, 1.0, alert = false))
    }

    @Test
    fun pupillesQuiSuiventLeRegard() {
        val grid = Array(EyeSprites.MISCHIEVOUS.size) { EyeSprites.MISCHIEVOUS[it].toCharArray() }
        EyeSprites.shiftPupils(grid, 1, 0)
        val pupils = grid.flatMapIndexed { r, row -> row.indices.filter { row[it] == 'o' }.map { r to it } }
        assertEquals(listOf(3 to 5, 3 to 6, 4 to 5, 4 to 6), pupils)
        // Un déplacement qui sortirait du blanc de l'œil est ignoré.
        EyeSprites.shiftPupils(grid, 0, -3)
        assertEquals('o', grid[3][5])
    }
}
