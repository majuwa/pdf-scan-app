package de.majuwa.android.pdfscan.imaging

import kotlin.math.hypot

/** Steps of the table that holds one edge. */
private const val STEPS = 256

/**
 * The page of an outline with curved edges: a Coons patch between its four edges. It is built in the
 * plane of the four corners, so that with straight edges it equals the [Homography] of the corners.
 * A page position is a share of the arc length of the edges.
 */
internal class CoonsMap(
    quad: Quad,
) : PageMap {
    private val plane = Homography(quad)

    // Each from the left or from the top of the page.
    private val top = Side(quad, 0, reversed = false)
    private val right = Side(quad, 1, reversed = false)
    private val bottom = Side(quad, 2, reversed = true)
    private val left = Side(quad, 3, reversed = true)

    override fun map(
        u: Double,
        v: Double,
        out: DoubleArray,
    ) {
        // The two ruled surfaces minus the part that both hold: the corners of the unit square.
        val x = (1 - v) * top.x(u) + v * bottom.x(u) + (1 - u) * left.x(v) + u * right.x(v) - u
        val y = (1 - v) * top.y(u) + v * bottom.y(u) + (1 - u) * left.y(v) + u * right.y(v) - v
        plane.map(x, y, out)
    }

    /** An edge in the plane of the corners, sampled at equal steps of its length. */
    private inner class Side(
        quad: Quad,
        index: Int,
        reversed: Boolean,
    ) {
        private val xs = DoubleArray(STEPS + 1)
        private val ys = DoubleArray(STEPS + 1)

        init {
            val path = quad.edgePath(index, STEPS).map { plane.inverse(it.x, it.y) }
            val points = if (reversed) path.asReversed() else path
            val lengths = DoubleArray(points.size)
            for (i in 1 until points.size) {
                lengths[i] = lengths[i - 1] + hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
            }
            var segment = 1
            for (i in 0..STEPS) {
                val wanted = lengths.last() * i / STEPS
                while (segment < STEPS && lengths[segment] < wanted) segment++
                val from = points[segment - 1]
                val to = points[segment]
                val length = lengths[segment] - lengths[segment - 1]
                val share = if (length > 0) (wanted - lengths[segment - 1]) / length else 0.0
                xs[i] = from.x + (to.x - from.x) * share
                ys[i] = from.y + (to.y - from.y) * share
            }
        }

        fun x(at: Double): Double = read(xs, at)

        fun y(at: Double): Double = read(ys, at)

        private fun read(
            values: DoubleArray,
            at: Double,
        ): Double {
            val position = at.coerceIn(0.0, 1.0) * STEPS
            val i = minOf(position.toInt(), STEPS - 1)
            return values[i] + (values[i + 1] - values[i]) * (position - i)
        }
    }
}
