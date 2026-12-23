package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadTest {
    private fun quad(vararg v: Double) =
        Quad(Point(v[0], v[1]), Point(v[2], v[3]), Point(v[4], v[5]), Point(v[6], v[7]))

    @Test
    fun defaultAndTiltedOutlinesAreValid() {
        assertTrue(Quad.DEFAULT.isValid())
        assertTrue(quad(0.2, 0.1, 0.9, 0.2, 0.8, 0.95, 0.05, 0.8).isValid())
        assertTrue(quad(0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0).isValid())
    }

    @Test
    fun crossingOutlineIsRejected() {
        assertFalse(quad(0.1, 0.1, 0.9, 0.1, 0.1, 0.9, 0.9, 0.9).isValid())
    }

    @Test
    fun concaveOutlineIsRejected() {
        assertFalse(quad(0.1, 0.1, 0.9, 0.1, 0.3, 0.3, 0.1, 0.9).isValid())
    }

    @Test
    fun collapsedOutlinesAreRejected() {
        // Two corners on one point, three corners on a line, and a tiny outline.
        assertFalse(quad(0.1, 0.1, 0.1, 0.1, 0.9, 0.9, 0.1, 0.9).isValid())
        assertFalse(quad(0.1, 0.1, 0.5, 0.5, 0.9, 0.9, 0.1, 0.9).isValid())
        assertFalse(quad(0.50, 0.50, 0.57, 0.50, 0.57, 0.57, 0.50, 0.57).isValid())
    }

    @Test
    fun mirroredOrderAndCornersOutsideThePhotoAreRejected() {
        assertFalse(quad(0.9, 0.1, 0.1, 0.1, 0.1, 0.9, 0.9, 0.9).isValid())
        assertFalse(quad(-0.1, 0.1, 0.9, 0.1, 0.9, 0.9, 0.1, 0.9).isValid())
        assertFalse(quad(0.1, 0.1, 0.9, 0.1, 0.9, 1.1, 0.1, 0.9).isValid())
    }

    @Test
    fun oneClockwiseTurnMakesTheBottomLeftCornerTheTopLeft() {
        val turned = Quad.DEFAULT.turned(1)
        assertEquals(Quad.DEFAULT.bottomLeft, turned.topLeft)
        assertEquals(Quad.DEFAULT.topLeft, turned.topRight)
        assertTrue(turned.isValid())
    }

    @Test
    fun fourTurnsGiveTheStartValue() {
        val start = quad(0.2, 0.1, 0.9, 0.2, 0.8, 0.95, 0.05, 0.8)
        assertEquals(
            start,
            start
                .turned(1)
                .turned(1)
                .turned(1)
                .turned(1),
        )
        assertEquals(start, start.turned(4))
        assertEquals(start.turned(3), start.turned(-1))
    }
}
