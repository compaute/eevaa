package fr.doubledammit.bulle

import fr.doubledammit.bulle.core.Corner
import fr.doubledammit.bulle.system.PostureLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostureLayoutTest {
    private val l = PostureLayout(
        screenW = 1080, screenH = 2340, size = 300, margin = 20,
        topInset = 80, bottomInset = 120, dockW = 60, dockH = 240, bandH = 180,
    )

    @Test
    fun coins() {
        val tr = l.pinned(Corner.TOP_RIGHT)
        assertEquals(1080 - 20 - 300, tr.x)
        assertEquals(100, tr.y)
        val bl = l.pinned(Corner.BOTTOM_LEFT)
        assertEquals(20, bl.x)
        assertEquals(2340 - 120 - 20 - 300, bl.y)
    }

    @Test
    fun nappeEnHautSurToutelargeur() {
        val b = l.squashedTop()
        assertEquals(0, b.y)
        assertEquals(1080, b.w)
    }

    @Test
    fun aimantationBordEtCoin() {
        val side = l.snap(200, 1000)
        assertEquals(20, side.x)
        assertEquals(1000, side.y)
        val corner = l.snap(800, 150)
        assertEquals(1080 - 20 - 300, corner.x)
        assertEquals(100, corner.y)
    }

    @Test
    fun repliQuandOnPousseContreLeBord() {
        assertEquals(true, l.pushedSide(-120))
        assertEquals(false, l.pushedSide(900))
        assertNull(l.pushedSide(400))
        val d = l.docked(left = false, centerY = 1200)
        assertEquals(1080 - 60, d.x)
        assertEquals(1200 - 120, d.y)
    }

    @Test
    fun zoneDeFermeture() {
        val (cx, cy) = l.closeCenter()
        assertTrue(l.inCloseZone(l.free(cx - 150, cy - 150).copy(y = cy - 150)))
        assertFalse(l.inCloseZone(l.start()))
    }
}
