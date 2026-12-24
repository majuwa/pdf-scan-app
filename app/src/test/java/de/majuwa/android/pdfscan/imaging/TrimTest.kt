package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimTest {
    private val outline = Quad(Point(0.2, 0.15), Point(0.85, 0.1), Point(0.95, 0.9), Point(0.1, 0.8))

    private fun PageMap.at(
        u: Double,
        v: Double,
    ): Point {
        val out = DoubleArray(2)
        map(u, v, out)
        return Point(out[0], out[1])
    }

    @Test
    fun `the trimmed page is the same perspective without a strip at each side`() {
        val whole = Homography(outline)
        val inner = Homography(outline.trimmed())

        for (u in listOf(0.0, 0.3, 1.0)) {
            for (v in listOf(0.0, 0.6, 1.0)) {
                val expected = whole.at(0.004 + 0.992 * u, 0.004 + 0.992 * v)
                val actual = inner.at(u, v)
                assertEquals(expected.x, actual.x, 1e-12)
                assertEquals(expected.y, actual.y, 1e-12)
            }
        }
        assertTrue(outline.trimmed().isValid())
    }
}
