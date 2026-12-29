package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

private const val WIDTH = 600
private const val HEIGHT = 800
private val TABLE = opaque(60, 45, 35)
private val PAPER = opaque(225, 220, 205)
private val INK = opaque(30, 30, 30)

class EdgeDetectorTest {
    private fun photo(paint: (Double, Double) -> Int): IntArray =
        IntArray(WIDTH * HEIGHT) { paint((it % WIDTH + 0.5) / WIDTH, (it / WIDTH + 0.5) / HEIGHT) }

    /** Whether the point lies in the convex [quad]. */
    private fun Quad.holds(
        x: Double,
        y: Double,
    ): Boolean =
        corners.indices.all {
            val a = corners[it]
            val b = corners[(it + 1) % corners.size]
            (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) >= 0
        }

    private fun detect(paint: (Double, Double) -> Int) = EdgeDetector.detect(photo(paint), WIDTH, HEIGHT)

    private fun page(
        quad: Quad,
        x: Double,
        y: Double,
    ): Int {
        if (!quad.holds(x, y)) return TABLE
        // Lines of text inside the page.
        val text = x in 0.3..0.7 && y in 0.25..0.75 && (y * 40).toInt() % 2 == 0 && (x * 90).toInt() % 3 != 0
        return if (text) INK else PAPER
    }

    private fun assertCorners(
        expected: Quad,
        actual: Quad,
    ) = expected.corners.zip(actual.corners).forEach { (a, b) ->
        assertTrue("$a, found $b", hypot(a.x - b.x, a.y - b.y) < 0.008)
    }

    @Test
    fun `a tilted page on a dark table is found at its corners`() {
        val quad = Quad(Point(0.18, 0.12), Point(0.85, 0.16), Point(0.88, 0.9), Point(0.12, 0.86))

        val found = detect { x, y -> page(quad, x, y) }

        assertNotNull(found)
        assertCorners(quad, checkNotNull(found))
        assertEquals(false, found.curved)
    }

    /** A page whose top and bottom edge bend upwards by [depth] in the middle. */
    private fun bentPage(
        depth: Double,
        inside: (Double) -> Int = { PAPER },
    ): (Double, Double) -> Int =
        { x, y ->
            val across = (x - 0.12) / 0.76
            val lift = 4 * depth * across * (1 - across)
            if (across in 0.0..1.0 && y + lift in 0.13..0.87) inside(y + lift) else TABLE
        }

    @Test
    fun `curved top and bottom edges are traced`() {
        val found = checkNotNull(detect(bentPage(0.04)))

        assertTrue(found.topBend.isNotEmpty() && found.bottomBend.isNotEmpty())
        assertTrue(found.leftBend.isEmpty() && found.rightBend.isEmpty())
        assertEquals(0.09, found.edgeMiddle(0).y, 0.006)
        assertEquals(0.83, found.edgeMiddle(2).y, 0.006)
    }

    @Test
    fun `a bent page becomes straight in the result`() {
        // A line that runs parallel to the edges, one third down the page.
        val line: (Double) -> Int = { y -> if (abs(y - (0.13 + 0.74 / 3)) < 0.006) INK else PAPER }
        val bare = bentPage(0.04)
        val lined = bentPage(0.04, line)
        // The line keeps a margin, as print does.
        val pixels = photo { x, y -> if (x in 0.15..0.85) lined(x, y) else bare(x, y) }
        val found = checkNotNull(EdgeDetector.detect(pixels, WIDTH, HEIGHT))
        val out = IntArray(WIDTH * HEIGHT)

        Resampler(IntArrayPixelSource(pixels, WIDTH, HEIGHT), found.pageMap(), WIDTH, HEIGHT).fill(0, HEIGHT, out)

        val rows =
            listOf(0.08, 0.25, 0.5, 0.75, 0.92).map { u ->
                val column = (u * WIDTH).toInt()
                (HEIGHT / 10 until HEIGHT * 9 / 10).filter { red(out[it * WIDTH + column]) < 128 }.average() / HEIGHT
            }
        assertTrue("the line is at $rows", rows.max() - rows.min() < 0.008)
        assertEquals(1.0 / 3, rows[2], 0.008)
    }

    @Test
    fun `a page that fills the photo gives no outline`() {
        assertNull(
            detect {
                x,
                y,
                ->
                page(Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0)), x, y)
            },
        )
    }

    @Test
    fun `unclear pictures give no outline`() {
        val random = Random(1)
        val plain = detect { _, _ -> PAPER }
        val noise = detect { _, _ -> random.nextInt(256).let { opaque(it, it, it) } }
        // A dark picture on a white page must not be taken for the page.
        val picture = detect { x, y -> if (x in 0.15..0.85 && y in 0.2..0.8) INK else PAPER }
        val round = detect { x, y -> if (hypot((x - 0.5) * 0.75, y - 0.5) < 0.33) PAPER else TABLE }
        val small = detect { x, y -> if (x in 0.4..0.6 && y in 0.4..0.6) PAPER else TABLE }
        val cut = detect { x, y -> if (x in 0.0..0.8 && y in 0.1..0.9) PAPER else TABLE }
        // Bent sides are not supported.
        val sides = detect { x, y -> if (bentPage(0.05)(y, x) == PAPER) PAPER else TABLE }

        listOf(plain, noise, picture, round, small, cut, sides).forEachIndexed { index, found ->
            assertNull("case $index", found)
        }
    }

    private val white = Quad(Point(0.1, 0.1), Point(0.9, 0.1), Point(0.9, 0.9), Point(0.1, 0.9))

    @Test
    fun `a page with a dark or coloured bar at its top is not cut off`() {
        val bars = listOf(opaque(25, 45, 110), opaque(20, 20, 20), opaque(150, 30, 30), opaque(40, 90, 60))
        for (bar in bars) {
            for (height in listOf(0.05, 0.1, 0.15)) {
                val found =
                    detect { x, y ->
                        if (white.holds(x, y) &&
                            y < 0.1 + 0.8 * height
                        ) {
                            bar
                        } else {
                            page(white, x, y)
                        }
                    }

                assertNull("bar $bar of $height", found)
            }
        }
    }

    @Test
    fun `a spread with a photo on the right page is not cut to its left page`() {
        val photo = opaque(70, 95, 110)

        val found = detect { x, y -> if (white.holds(x, y) && x > 0.6) photo else page(white, x, y) }

        assertNull(found)
    }

    @Test
    fun `a light box on a coloured page that fills the photo is not taken for the page`() {
        val cases = listOf(Triple(0.76, 0.65, opaque(30, 60, 170)), Triple(0.6, 0.5, opaque(180, 30, 30)))
        for ((width, height, colour) in cases) {
            val found =
                detect { x, y ->
                    if (abs(x - 0.5) < width / 2 && abs(y - 0.5) < height / 2) page(white, x, y) else colour
                }

            assertNull("$width x $height", found)
        }
    }
}
