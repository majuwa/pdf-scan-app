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

/**
 * The page outline: four corners, clockwise on screen, starting at the top left of the page. Each
 * edge can be curved by points between its corners, listed in the same clockwise direction; an edge
 * without them is straight.
 */
@Serializable
data class Quad(
    val topLeft: Point,
    val topRight: Point,
    val bottomRight: Point,
    val bottomLeft: Point,
    val topBend: List<Point> = emptyList(),
    val rightBend: List<Point> = emptyList(),
    val bottomBend: List<Point> = emptyList(),
    val leftBend: List<Point> = emptyList(),
) {
    val corners: List<Point>
        get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    /** The points of each edge; edge `i` runs from corner `i` to the next one. */
    val bends: List<List<Point>>
        get() = listOf(topBend, rightBend, bottomBend, leftBend)

    val curved: Boolean
        get() = bends.any { it.isNotEmpty() }

    /**
     * The same area with the page turned by [quarterTurns] steps of 90° clockwise.
     * Only the role of each corner changes.
     */
    fun turned(quarterTurns: Int): Quad {
        val shift = quarterTurns.mod(SIDES)

        fun <T> List<T>.shifted() = List(SIDES) { this[(it - shift).mod(SIDES)] }
        return of(corners.shifted(), bends.shifted())
    }

    /**
     * True when the outline lies inside the photo, is convex, keeps its clockwise order
     * and is large enough to straighten a page from it. Curved edges must also stay inside the
     * photo and must not cross.
     */
    fun isValid(): Boolean {
        val points = corners
        val inside = points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 }
        val proper = inside && points.indices.all { isProperCorner(points, it) } && area() >= MIN_AREA
        return proper && (!curved || hasUsableCurves())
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
        /** The number of corners and of edges. */
        const val SIDES = 4

        /** The outline with the four [corners] and the four lists of edge points. */
        fun of(
            corners: List<Point>,
            bends: List<List<Point>>,
        ): Quad = Quad(corners[0], corners[1], corners[2], corners[3], bends[0], bends[1], bends[2], bends[3])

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
