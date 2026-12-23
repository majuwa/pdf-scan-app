package de.majuwa.android.pdfscan.imaging

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

/** A point as fractions (0..1) of the upright photo; x grows to the right, y downwards. */
@Serializable
data class Point(
    val x: Double,
    val y: Double,
)

/** The page outline: four corners, clockwise on screen, starting at the top left of the page. */
@Serializable
data class Quad(
    val topLeft: Point,
    val topRight: Point,
    val bottomRight: Point,
    val bottomLeft: Point,
) {
    val corners: List<Point>
        get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    /**
     * The same area with the page turned by [quarterTurns] steps of 90° clockwise.
     * Only the role of each corner changes.
     */
    fun turned(quarterTurns: Int): Quad {
        val points = corners
        val shift = quarterTurns.mod(points.size)

        fun at(index: Int) = points[(index - shift).mod(points.size)]
        return Quad(at(0), at(1), at(2), at(3))
    }

    /**
     * True when the outline lies inside the photo, is convex, keeps its clockwise order
     * and is large enough to straighten a page from it.
     */
    fun isValid(): Boolean {
        val points = corners
        val inside = points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 }
        return inside && points.indices.all { isProperCorner(points, it) } && area() >= MIN_AREA
    }

    private fun isProperCorner(
        points: List<Point>,
        index: Int,
    ): Boolean {
        val previous = points[(index - 1).mod(points.size)]
        val corner = points[index]
        val next = points[(index + 1).mod(points.size)]
        val inX = corner.x - previous.x
        val inY = corner.y - previous.y
        val outX = next.x - corner.x
        val outY = next.y - corner.y
        val outLength = hypot(outX, outY)
        // Positive for a clockwise turn, because y points down.
        val cross = inX * outY - inY * outX
        return outLength >= MIN_EDGE && cross >= MIN_CORNER_SINE * hypot(inX, inY) * outLength
    }

    private fun area(): Double {
        val points = corners
        val twice =
            points.indices.sumOf {
                val a = points[it]
                val b = points[(it + 1) % points.size]
                a.x * b.y - b.x * a.y
            }
        return abs(twice) / 2
    }

    companion object {
        private const val DEFAULT_INSET = 0.05
        private const val MIN_EDGE = 0.05
        private const val MIN_AREA = 0.01

        /** Sine of the smallest accepted deviation from a straight line at a corner (about 3°). */
        private const val MIN_CORNER_SINE = 0.05

        /** The outline of a new page: a rectangle slightly inside the photo edges. */
        val DEFAULT =
            Quad(
                Point(DEFAULT_INSET, DEFAULT_INSET),
                Point(1 - DEFAULT_INSET, DEFAULT_INSET),
                Point(1 - DEFAULT_INSET, 1 - DEFAULT_INSET),
                Point(DEFAULT_INSET, 1 - DEFAULT_INSET),
            )
    }
}
