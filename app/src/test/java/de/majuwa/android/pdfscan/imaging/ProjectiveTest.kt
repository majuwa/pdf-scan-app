package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class ProjectiveTest {
    private val known = Projective(doubleArrayOf(1.05, 0.08, 30.0, -0.06, 0.95, -12.0, 1e-5, -2e-5, 1.0))
    private val random = Random(3)
    private val points = List(60) { Point(random.nextDouble(0.0, 1800.0), random.nextDouble(0.0, 2400.0)) }

    private fun assertMaps(found: Projective) {
        points.forEach {
            val expected = known.apply(it)
            assertEquals(expected.x, found.apply(it).x, 0.01)
            assertEquals(expected.y, found.apply(it).y, 0.01)
        }
    }

    @Test
    fun `a known transform is recovered`() {
        assertMaps(checkNotNull(Projective.fit(points, points.map { known.apply(it) })))
    }

    @Test
    fun `forty percent outliers are ignored`() {
        val to =
            points.mapIndexed { index, point ->
                if (index % 5 < 2) Point(random.nextDouble(0.0, 1800.0), 10.0 * index) else known.apply(point)
            }

        val fit = checkNotNull(robustProjective(points, to, 2.0))

        assertEquals(36, fit.inliers)
        assertMaps(fit.transform)
    }

    @Test
    fun `too few or collinear points give nothing`() {
        val three = points.take(3)
        val line = List(8) { Point(it * 10.0, it * 20.0) }

        assertNull(Projective.fit(three, three))
        assertNull(robustProjective(three, three, 2.0))
        assertNull(Projective.fit(line, line))
    }

    @Test
    fun `one transform after another`() {
        val twice = known.after(Projective.IDENTITY).apply(points[0])

        assertEquals(known.apply(points[0]), twice)
        assertNotNull(Projective.fit(points, points))
    }

    @Test
    fun `a map is continued linearly beyond the page`() {
        val map =
            PageMap { u, v, out ->
                out[0] = 0.2 + 0.5 * u + 0.1 * v
                out[1] = 0.1 + 0.8 * v
            }
        val out = DoubleArray(2)

        map.extended().map(-0.1, 1.2, out)

        assertEquals(0.2 - 0.05 + 0.12, out[0], 1e-9)
        assertEquals(0.1 + 0.96, out[1], 1e-9)
    }
}
