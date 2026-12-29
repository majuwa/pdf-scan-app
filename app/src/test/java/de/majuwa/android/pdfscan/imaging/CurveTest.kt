package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CurveTest {
    private val square = Quad(Point(0.1, 0.1), Point(0.9, 0.1), Point(0.9, 0.9), Point(0.1, 0.9))

    private val tilted = Quad(Point(0.2, 0.15), Point(0.85, 0.1), Point(0.95, 0.9), Point(0.1, 0.8))

    private fun PageMap.at(
        u: Double,
        v: Double,
    ): Point {
        val out = DoubleArray(2)
        map(u, v, out)
        return Point(out[0], out[1])
    }

    private fun assertNear(
        expected: Point,
        actual: Point,
        tolerance: Double = 1e-9,
    ) {
        assertEquals("x", expected.x, actual.x, tolerance)
        assertEquals("y", expected.y, actual.y, tolerance)
    }

    @Test
    fun `with straight edges the patch equals the homography`() {
        val patch = CoonsMap(tilted)
        val homography = Homography(tilted)

        for (u in listOf(0.0, 0.13, 0.5, 0.99, 1.0)) {
            for (v in listOf(0.0, 0.4, 1.0)) assertNear(homography.at(u, v), patch.at(u, v))
        }
    }

    @Test
    fun `the inverse of the homography leads back`() {
        val homography = Homography(tilted)
        val there = homography.at(0.3, 0.8)

        assertNear(Point(0.3, 0.8), homography.inverse(there.x, there.y))
    }

    @Test
    fun `a curved edge runs through its handle and ends at the corners`() {
        val bent = square.bending(0, Point(0.5, 0.05))
        val map = bent.pageMap()

        assertTrue(bent.isValid())
        assertNear(Point(0.5, 0.05), bent.edgeMiddle(0))
        assertNear(Point(0.5, 0.05), map.at(0.5, 0.0), 1e-4)
        assertNear(bent.topLeft, map.at(0.0, 0.0))
        assertNear(bent.topRight, map.at(1.0, 0.0))
        assertNear(Point(0.5, 0.9), map.at(0.5, 1.0))
    }

    @Test
    fun `lines parallel to two edges that bend alike are straight in the page`() {
        val bent = square.bending(0, Point(0.5, 0.05)).bending(2, Point(0.5, 0.85))
        val map = bent.pageMap()

        // In the photo the line one third down follows the same bend as the edges.
        val middle = map.at(0.5, 1.0 / 3).y
        val end = map.at(0.0, 1.0 / 3).y
        assertEquals(-0.05, middle - end, 1e-4)
        for (u in listOf(0.2, 0.35, 0.7)) {
            val point = map.at(u, 1.0 / 3)
            val alongTop = bent.edge(0).relative(point)
            assertEquals(end + bent.edge(0).offset(alongTop.along) * 0.8, point.y, 1e-3)
        }
    }

    @Test
    fun `bending back to the straight line removes the curve`() {
        val bent = square.bending(2, Point(0.5, 0.95))

        assertTrue(bent.curved)
        assertFalse(bent.bending(2, Point(0.5, 0.9005)).curved)
        assertEquals(square, bent.straightened())
    }

    @Test
    fun `turning and moving a corner keep the curve on its edge`() {
        val bent = square.bending(0, Point(0.5, 0.05))

        assertEquals(bent.topBend, bent.turned(1).rightBend)
        assertEquals(bent, bent.turned(1).turned(3))
        val moved = bent.movingCorner(1, Point(0.9, 0.2))
        assertNear(Point(0.9, 0.2), moved.topRight)
        assertEquals(bent.edge(0).offset(0.5), moved.edge(0).offset(0.5), 1e-9)
    }

    @Test
    fun `curves that cross, leave the photo or bend too far are invalid`() {
        val crossing = square.copy(topBend = listOf(Point(0.5, 0.6)), bottomBend = listOf(Point(0.5, 0.4)))
        val outside = Quad.DEFAULT.bending(0, Point(0.5, -0.01))
        val disordered = square.copy(topBend = listOf(Point(0.7, 0.1), Point(0.3, 0.1)))
        val deep = square.bending(0, Point(0.5, 0.5))

        for (quad in listOf(crossing, outside, disordered, deep)) assertFalse("$quad", quad.isValid())
    }

    @Test
    fun `the arc length of a curved edge decides the size`() {
        // Both edges bend 100 pixels over 800, as parabolas.
        val bent = square.bending(0, Point(0.5, 0.0)).bending(2, Point(0.5, 0.8))
        val steps = 100_000
        val arc =
            (0 until steps).sumOf {
                fun height(t: Double) = 400 * t * (1 - t)
                val from = it.toDouble() / steps
                val to = (it + 1.0) / steps
                hypot(800.0 / steps, height(to) - height(from))
            }

        val size = PageSize.of(bent, 1000, 1000, PageFormat.A4)

        // The page is wider than high by its curve alone, and the width sets the resolution.
        assertEquals(297.0, size.widthMm, 0.0)
        assertEquals(arc, size.sourceDpi * 297.0 / 25.4, 0.1)
        assertTrue(arc > 830)
    }

    @Test
    fun `dragging an asymmetric curve back makes it straight`() {
        val traced =
            square.copy(
                topBend =
                    listOf(Point(0.2, 0.09), Point(0.3, 0.085), Point(0.5, 0.08), Point(0.7, 0.06), Point(0.8, 0.04)),
            )
        assertTrue(traced.isValid())

        val half = traced.bending(0, Point(0.5, 0.09))

        traced.edge(0).points.zip(half.edge(0).points).forEach { (before, after) ->
            assertEquals(before.inward / 2, after.inward, 1e-9)
        }
        assertFalse(half.bending(0, Point(0.5, 0.1)).curved)
        assertFalse(traced.bending(0, Point(0.5, 0.1001)).curved)
    }

    @Test
    fun `half pages of a curved page stay curved and meet`() {
        val bent = square.bending(0, Point(0.5, 0.05)).bending(2, Point(0.5, 0.85))

        val (left, right) = checkNotNull(bent.halves())

        assertNear(left.topRight, right.topLeft)
        assertNear(bent.edgeMiddle(0), left.topRight, 1e-4)
        assertTrue(left.curved && right.curved && left.rightBend.isEmpty())
        val map = bent.pageMap()
        assertNear(map.at(0.25, 0.0), left.pageMap().at(0.5, 0.0), 2e-3)
    }

    @Test
    fun `whether a curved outline is usable does not depend on the turn of the page`() {
        // Found by search: each was valid for two turns only, when the fold test used one diagonal.
        val first =
            Quad(Point(0.16, 0.11), Point(0.77, 0.22), Point(0.82, 0.79), Point(0.26, 0.81))
                .bendingBy(0, -0.19)
                .bendingBy(1, -0.21)
                .bendingBy(2, 0.11)
                .bendingBy(3, -0.11)
        val second =
            Quad(Point(0.19, 0.12), Point(0.74, 0.16), Point(0.71, 0.76), Point(0.23, 0.89))
                .bendingBy(1, -0.17)
                .bendingBy(2, -0.21)

        for (quad in listOf(first, second)) {
            assertEquals("$quad", 1, (0..3).map { quad.turned(it).isValid() }.distinct().size)
        }
    }
}
