package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class HomographyTest {
    private val tilted = Quad(Point(0.2, 0.1), Point(0.9, 0.2), Point(0.8, 0.95), Point(0.05, 0.8))

    private fun assertCorners(outline: Quad) {
        val map = Homography(outline)
        val out = DoubleArray(2)
        val pageCorners = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0)
        pageCorners.zip(outline.corners).forEach { (page, photo) ->
            map.map(page.first, page.second, out)
            assertEquals(photo.x, out[0], 1e-9)
            assertEquals(photo.y, out[1], 1e-9)
        }
    }

    @Test
    fun outputCornersMapToTheOutlineCorners() {
        assertCorners(Quad.DEFAULT)
        for (turns in 0..3) assertCorners(tilted.turned(turns))
    }

    @Test
    fun knownPerspectiveIsRecovered() {
        fun known(
            u: Double,
            v: Double,
        ): Point {
            val w = 0.25 * u - 0.15 * v + 1
            return Point((0.7 * u + 0.05 * v + 0.1) / w, (-0.04 * u + 0.6 * v + 0.15) / w)
        }

        val map = Homography(Quad(known(0.0, 0.0), known(1.0, 0.0), known(1.0, 1.0), known(0.0, 1.0)))
        val out = DoubleArray(2)
        for (i in 0..10) {
            for (j in 0..10) {
                map.map(i / 10.0, j / 10.0, out)
                val expected = known(i / 10.0, j / 10.0)
                assertEquals(expected.x, out[0], 0.001)
                assertEquals(expected.y, out[1], 0.001)
            }
        }
    }
}
