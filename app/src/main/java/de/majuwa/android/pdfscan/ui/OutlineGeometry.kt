package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.bending
import de.majuwa.android.pdfscan.imaging.edgeMiddle
import de.majuwa.android.pdfscan.imaging.movingCorner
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

    /**
     * The handle within [radius] pixels of the position: a corner, or else the middle of one of the
     * [bendable] edges.
     */
    fun handleAt(
        outline: Quad,
        bendable: List<Int>,
        screenX: Float,
        screenY: Float,
        radius: Float,
    ): Handle? =
        cornerAt(outline, screenX, screenY, radius)?.let(Handle::Corner)
            ?: bendable
                .map { it to toScreen(outline.edgeMiddle(it)) }
                .map { (edge, middle) -> edge to hypot(middle.x - screenX, middle.y - screenY) }
                .filter { it.second <= radius }
                .minByOrNull { it.second }
                ?.let { Handle.Middle(it.first) }

    private companion object {
        const val QUARTERS = 4
    }
}

/** What can be dragged: corner [index] of [Quad.corners], or the middle of edge [index]. */
sealed interface Handle {
    val index: Int

    data class Corner(
        override val index: Int,
    ) : Handle

    data class Middle(
        override val index: Int,
    ) : Handle

    /** Where the handle sits on [outline]. */
    fun on(outline: Quad): Point =
        when (this) {
            is Corner -> outline.corners[index]
            is Middle -> outline.edgeMiddle(index)
        }
}

/**
 * The edges that have a handle in the middle: those shown at the top and bottom of the page turned by
 * [quarterTurns], and every curved one, so that it can be changed back.
 */
fun Quad.bendableEdges(quarterTurns: Int): List<Int> {
    // Edge k of the turned outline is edge k - turns of the stored one.
    val shown = listOf(0, 2).map { (it - quarterTurns).mod(Quad.SIDES) }
    return (0 until Quad.SIDES).filter { it in shown || bends[it].isNotEmpty() }
}

/**
 * The outline with [handle] moved to [target]. A corner stops at the photo edge; a move that would
 * leave no usable page is refused.
 */
fun Quad.moved(
    handle: Handle,
    target: Point,
): Quad {
    val inside = Point(target.x.coerceIn(0.0, 1.0), target.y.coerceIn(0.0, 1.0))
    return when (handle) {
        is Handle.Corner -> withCorner(handle.index, inside)
        is Handle.Middle -> bending(handle.index, inside).takeIf(Quad::isValid) ?: this
    }
}

/** The outline with corner [index] moved to [target], as [moved] does it. */
fun Quad.withCorner(
    index: Int,
    target: Point,
): Quad {
    val moved = movingCorner(index, Point(target.x.coerceIn(0.0, 1.0), target.y.coerceIn(0.0, 1.0)))
    return if (moved.isValid()) moved else this
}
