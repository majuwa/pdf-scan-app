package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val TOLERANCE = 1e-6

class OutlineGeometryTest {
    // A 400 x 200 photo in a 220 x 420 view with a margin of 10.
    private fun frame(turns: Int) = PhotoFrame(400, 200, 220, 420, 10f, turns)

    @Test
    fun `the photo is fitted and centred`() {
        val frame = frame(0)

        assertEquals(10f, frame.left)
        assertEquals(160f, frame.top)
        assertEquals(200f, frame.width)
        assertEquals(100f, frame.height)
    }

    @Test
    fun `a turned photo swaps its sides`() {
        val frame = frame(1)

        assertEquals(200f, frame.width)
        assertEquals(400f, frame.height)
    }

    @Test
    fun `turning moves a corner clockwise`() {
        val topLeft = Point(0.0, 0.0)
        val expected =
            listOf(
                ScreenPoint(10f, 160f),
                ScreenPoint(210f, 10f),
                ScreenPoint(210f, 260f),
                ScreenPoint(10f, 410f),
            )

        assertEquals(expected, List(4) { frame(it).toScreen(topLeft) })
    }

    @Test
    fun `screen and photo coordinates convert back and forth for every turn`() {
        val point = Point(0.2, 0.7)
        for (turns in 0..3) {
            val screen = frame(turns).toScreen(point)
            val back = frame(turns).toPhoto(screen.x, screen.y)

            assertEquals(point.x, back.x, TOLERANCE)
            assertEquals(point.y, back.y, TOLERANCE)
        }
    }

    @Test
    fun `the nearest corner within the touch radius is taken`() {
        val frame = frame(0)
        val corner = frame.toScreen(Quad.DEFAULT.bottomRight)

        assertEquals(2, frame.cornerAt(Quad.DEFAULT, corner.x + 20, corner.y, 24f))
        assertNull(frame.cornerAt(Quad.DEFAULT, corner.x + 30, corner.y, 24f))
    }

    @Test
    fun `a corner stops at the photo edge`() {
        val moved = Quad.DEFAULT.withCorner(0, Point(-0.4, -2.0))

        assertEquals(Point(0.0, 0.0), moved.topLeft)
    }

    @Test
    fun `a move that crosses, dents or collapses the outline is refused`() {
        val outline = Quad.DEFAULT

        assertEquals(outline, outline.withCorner(0, Point(0.97, 0.97)))
        assertEquals(outline, outline.withCorner(0, Point(0.6, 0.6)))
        assertEquals(outline, outline.withCorner(0, outline.topRight))
    }
}
