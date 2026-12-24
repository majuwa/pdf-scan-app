package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WHITE = -1
private const val BLACK = OPAQUE

class ResamplerTest {
    /** A board of 8 x 8 squares, [side] pixels wide and high. */
    private fun checkerboard(side: Int) =
        IntArray(side * side) {
            val column = it % side * 8 / side
            val row = it / side * 8 / side
            if ((column + row) % 2 == 0) WHITE else BLACK
        }

    private val outline = Quad(Point(0.2, 0.15), Point(0.85, 0.1), Point(0.95, 0.9), Point(0.1, 0.8))

    private fun render(
        source: PixelSource,
        map: PageMap,
        width: Int,
        height: Int,
        band: Int,
    ): IntArray {
        val resampler = Resampler(source, map, width, height)
        val result = IntArray(width * height)
        val buffer = IntArray(width * band)
        for (row in 0 until height step band) {
            val rows = minOf(band, height - row)
            resampler.fill(row, rows, buffer)
            buffer.copyInto(result, row * width, 0, rows * width)
        }
        return result
    }

    @Test
    fun checkerboardUnderAKnownPerspective() {
        // The source is a flat board; the outline selects a perspective view of it.
        val side = 800
        val map = Homography(outline)
        val size = 400
        val result = render(IntArrayPixelSource(checkerboard(side), side, side), map, size, size, size)
        val point = DoubleArray(2)
        var checked = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                map.map((x + 0.5) / size, (y + 0.5) / size, point)
                val boardX = point[0] * 8
                val boardY = point[1] * 8
                // Away from square edges the colour is exact.
                if (boardX % 1 !in 0.05..0.95 || boardY % 1 !in 0.05..0.95) continue
                val expected = if ((boardX.toInt() + boardY.toInt()) % 2 == 0) WHITE else BLACK
                assertEquals(expected, result[y * size + x])
                checked++
            }
        }
        assertTrue(checked > size * size / 2)
    }

    @Test
    fun interpolatesBetweenPixels() {
        val source = IntArrayPixelSource(intArrayOf(BLACK, WHITE), 2, 1)
        val result =
            render(source, { u, _, out ->
                out[0] = u
                out[1] = 0.5
            }, 4, 1, 1)
        assertArrayEquals(intArrayOf(0, 64, 191, 255), IntArray(4) { red(result[it]) })
    }

    @Test
    fun bandsEqualOneFullPass() {
        val side = 500
        val source = IntArrayPixelSource(checkerboard(side), side, side)
        val map = Homography(outline.turned(1))
        val full = render(source, map, 600, 130, 130)
        assertArrayEquals(full, render(source, map, 600, 130, 7))
        assertArrayEquals(full, render(source, map, 600, 130, 64))
    }

    @Test
    fun transparentPixelsAreBlendedOntoWhite() {
        // Fully transparent, half transparent black, half transparent red and opaque black.
        val pixels = intArrayOf(0, 0x80 shl 24, (0x80 shl 24) or 0xFF0000, BLACK)
        val result =
            render(IntArrayPixelSource(pixels, 4, 1), { u, v, out ->
                out[0] = u
                out[1] = v
            }, 4, 1, 1)
        assertArrayEquals(intArrayOf(WHITE, opaque(127, 127, 127), opaque(255, 127, 127), BLACK), result)
    }

    @Test
    fun neverReadsOutsideTheImage() {
        // IntArrayPixelSource fails on a rectangle outside the image.
        val source = IntArrayPixelSource(IntArray(5 * 3) { WHITE }, 5, 3)
        val full = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))
        assertTrue(render(source, Homography(full), 40, 30, 8).all { it == WHITE })
        val beyond =
            PageMap { u, v, out ->
                out[0] = u * 3 - 1
                out[1] = v * 3 - 1
            }
        assertTrue(render(source, beyond, 40, 30, 8).all { it == WHITE })
    }
}
