package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlin.math.hypot

/** A position in the outline view, in pixels. */
data class ScreenPoint(
    val x: Float,
    val y: Float,
)

/**
 * Where the photo sits in the outline view: turned by [quarterTurns] steps of 90° clockwise and as
 * large as fits with a margin of [inset] pixels, which leaves room for the handles at its edges.
 */
class PhotoFrame(
    photoWidth: Int,
    photoHeight: Int,
    viewWidth: Int,
    viewHeight: Int,
    inset: Float,
    quarterTurns: Int,
) {
    private val turns = quarterTurns.mod(QUARTERS)
    val left: Float
    val top: Float
    val width: Float
    val height: Float

    init {
        val sideways = turns % 2 == 1
        val shownWidth = if (sideways) photoHeight else photoWidth
        val shownHeight = if (sideways) photoWidth else photoHeight
        val scale =
            minOf(
                (viewWidth - 2 * inset).coerceAtLeast(1f) / shownWidth,
                (viewHeight - 2 * inset).coerceAtLeast(1f) / shownHeight,
            )
        width = shownWidth * scale
        height = shownHeight * scale
        left = (viewWidth - width) / 2
        top = (viewHeight - height) / 2
    }

    /** The place in the view of a point given as fractions of the upright photo. */
    fun toScreen(point: Point): ScreenPoint {
        val (x, y) =
            when (turns) {
                1 -> 1 - point.y to point.x
                2 -> 1 - point.x to 1 - point.y
                3 -> point.y to 1 - point.x
                else -> point.x to point.y
            }
        return ScreenPoint((left + x * width).toFloat(), (top + y * height).toFloat())
    }

    /** The reverse of [toScreen]; the result can lie outside the photo. */
    fun toPhoto(
        screenX: Float,
        screenY: Float,
    ): Point {
        val x = ((screenX - left) / width).toDouble()
        val y = ((screenY - top) / height).toDouble()
        return when (turns) {
            1 -> Point(y, 1 - x)
            2 -> Point(1 - x, 1 - y)
            3 -> Point(1 - y, x)
            else -> Point(x, y)
        }
    }

    /** The index in [Quad.corners] of the nearest corner within [radius] pixels, or null. */
    fun cornerAt(
        outline: Quad,
        screenX: Float,
        screenY: Float,
        radius: Float,
    ): Int? {
        val distances =
            outline.corners.map {
                val corner = toScreen(it)
                hypot(corner.x - screenX, corner.y - screenY)
            }
        val nearest = distances.indices.minBy { distances[it] }
        return nearest.takeIf { distances[it] <= radius }
    }

    private companion object {
        const val QUARTERS = 4
    }
}

/**
 * The outline with corner [index] moved to [target]. The corner stops at the photo edge; a move that
 * would leave no usable page is refused.
 */
fun Quad.withCorner(
    index: Int,
    target: Point,
): Quad {
    val points = corners.toMutableList()
    points[index] = Point(target.x.coerceIn(0.0, 1.0), target.y.coerceIn(0.0, 1.0))
    val moved = Quad(points[0], points[1], points[2], points[3])
    return if (moved.isValid()) moved else this
}
