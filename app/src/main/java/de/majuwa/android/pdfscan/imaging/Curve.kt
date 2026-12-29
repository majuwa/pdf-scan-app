package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs

/** Where the handle of an edge sits, as a share of the way between its corners. */
private const val MIDDLE = 0.5

/** Edge points whose offset is below this share of the edge length count as straight. */
private const val STRAIGHT_OFFSET = 0.004

/** The largest offset of a curve, as a share of the edge length. */
private const val MAX_OFFSET = 0.25

/** The smallest distance between two edge points along the edge, as a share of its length. */
private const val MIN_STEP = 0.02

/** Cells per side of the grid that finds crossing curves. */
private const val CHECK_CELLS = 32

private const val SLACK = 1e-9

/** Points put on each curved edge of a half page. */
private const val HALF_POINTS = 3

/**
 * A point relative to the straight line between the corners of an edge: [along] it from the start (0)
 * to the end (1), and [inward] from it in edge lengths, positive towards the inside of the page.
 */
internal data class ChordPoint(
    val along: Double,
    val inward: Double,
)

/**
 * One edge of the outline: a curve through its corners and points, interpolated with PCHIP
 * (Fritsch and Carlson), which does not overshoot between the points.
 */
internal class EdgeCurve(
    private val start: Point,
    private val end: Point,
    points: List<Point>,
) {
    val points: List<ChordPoint> = points.map(::relative)
    private val alongs = doubleArrayOf(0.0) + this.points.map { it.along } + 1.0
    private val offsets = doubleArrayOf(0.0) + this.points.map { it.inward } + 0.0
    private val slopes by lazy { pchipSlopes(alongs, offsets) }

    fun relative(point: Point): ChordPoint {
        val x = end.x - start.x
        val y = end.y - start.y
        val lengthSquared = x * x + y * y
        val px = point.x - start.x
        val py = point.y - start.y
        return ChordPoint((px * x + py * y) / lengthSquared, (py * x - px * y) / lengthSquared)
    }

    fun place(point: ChordPoint): Point {
        val x = end.x - start.x
        val y = end.y - start.y
        return Point(start.x + point.along * x - point.inward * y, start.y + point.along * y + point.inward * x)
    }

    /** The offset of the curve from the straight line at [along] (0..1). */
    fun offset(along: Double): Double {
        if (points.isEmpty()) return 0.0
        var i = 0
        while (i < alongs.size - 2 && along > alongs[i + 1]) i++
        val step = alongs[i + 1] - alongs[i]
        val t = (along - alongs[i]) / step
        val rest = 1 - t
        return offsets[i] * (1 + 2 * t) * rest * rest + step * slopes[i] * t * rest * rest +
            offsets[i + 1] * t * t * (3 - 2 * t) - step * slopes[i + 1] * t * t * rest
    }

    fun at(along: Double): Point = place(ChordPoint(along, offset(along)))
}

private fun pchipSlopes(
    x: DoubleArray,
    y: DoubleArray,
): DoubleArray {
    val last = x.lastIndex
    val h = DoubleArray(last) { x[it + 1] - x[it] }
    val delta = DoubleArray(last) { (y[it + 1] - y[it]) / h[it] }
    val slopes = DoubleArray(x.size)
    for (i in 1 until last) {
        if (delta[i - 1] * delta[i] > 0) {
            val first = 2 * h[i] + h[i - 1]
            val second = h[i] + 2 * h[i - 1]
            slopes[i] = (first + second) / (first / delta[i - 1] + second / delta[i])
        }
    }
    slopes[0] = endSlope(h[0], h[1], delta[0], delta[1])
    slopes[last] = endSlope(h[last - 1], h[last - 2], delta[last - 1], delta[last - 2])
    return slopes
}

/** The slope at an end, from the two intervals next to it. */
private fun endSlope(
    near: Double,
    far: Double,
    nearDelta: Double,
    farDelta: Double,
): Double {
    val slope = ((2 * near + far) * nearDelta - near * farDelta) / (near + far)
    return when {
        slope * nearDelta <= 0 -> 0.0
        nearDelta * farDelta <= 0 && abs(slope) > 3 * abs(nearDelta) -> 3 * nearDelta
        else -> slope
    }
}

internal fun Quad.edge(index: Int): EdgeCurve =
    EdgeCurve(corners[index], corners[(index + 1) % Quad.SIDES], bends[index])

/** The middle of edge [index], on its curve. */
fun Quad.edgeMiddle(index: Int): Point = edge(index).at(MIDDLE)

/** [count] + 1 points along edge [index], from its corner to the next one. */
fun Quad.edgePath(
    index: Int,
    count: Int,
): List<Point> {
    val curve = edge(index)
    return List(count + 1) { curve.at(it.toDouble() / count) }
}

/** Corner [index] moved to [target]. The curves keep their shape relative to their corners. */
fun Quad.movingCorner(
    index: Int,
    target: Point,
): Quad {
    val moved = corners.toMutableList().also { it[index] = target }
    val points =
        List(Quad.SIDES) { side ->
            val old = edge(side)
            val new = EdgeCurve(moved[side], moved[(side + 1) % Quad.SIDES], emptyList())
            old.points.map(new::place)
        }
    return Quad.of(moved, points)
}

/**
 * Bends edge [index] so that its middle follows [target]; only the distance from the straight line
 * counts. Towards the line, the other points of the curve shrink in the same proportion; away from
 * it they follow, less the closer they are to a corner. An edge whose middle is brought back onto
 * the line is straight.
 */
fun Quad.bending(
    index: Int,
    target: Point,
): Quad {
    val curve = edge(index)
    return withMiddle(index, curve.relative(target).inward)
}

/** Bends the middle of edge [index] by [amount] edge lengths further into the page. */
fun Quad.bendingBy(
    index: Int,
    amount: Double,
): Quad = withMiddle(index, edge(index).offset(MIDDLE) + amount)

private fun Quad.withMiddle(
    index: Int,
    offset: Double,
): Quad {
    val curve = edge(index)
    val old = curve.offset(MIDDLE)
    val wasBent = abs(old) >= STRAIGHT_OFFSET
    if (wasBent && abs(offset) < STRAIGHT_OFFSET) return withEdge(index, emptyList())

    val shrink = if (wasBent) (offset / old).coerceIn(0.0, 1.0) else 1.0
    val rest = offset - old * shrink
    val others = curve.points.filter { abs(it.along - MIDDLE) >= MIN_STEP }
    val moved =
        (
            others.map { it.copy(inward = it.inward * shrink + rest * 4 * it.along * (1 - it.along)) } +
                ChordPoint(MIDDLE, offset)
        ).sortedBy { it.along }
    val straight = moved.all { abs(it.inward) < STRAIGHT_OFFSET }
    return withEdge(index, if (straight) emptyList() else moved.map(curve::place))
}

private fun Quad.withEdge(
    index: Int,
    points: List<Point>,
): Quad = Quad.of(corners, bends.toMutableList().also { it[index] = points })

/** The same corners with straight edges. */
fun Quad.straightened(): Quad = Quad(topLeft, topRight, bottomRight, bottomLeft)

/** The left and the right half of the page, or null when a half would be too small to be a page. */
fun Quad.halves(): Pair<Quad, Quad>? {
    val map = pageMap()
    val out = DoubleArray(2)

    fun at(
        u: Double,
        v: Double,
    ): Point {
        map.map(u, v, out)
        return Point(out[0].coerceIn(0.0, 1.0), out[1].coerceIn(0.0, 1.0))
    }

    fun half(
        from: Double,
        to: Double,
    ): Quad {
        fun between(share: Double) = from + (to - from) * share

        fun inner(
            points: List<Point>,
            place: (Double) -> Point,
        ): List<Point> =
            if (points.isEmpty()) {
                emptyList()
            } else {
                List(HALF_POINTS) { place((it + 1.0) / (HALF_POINTS + 1)) }
            }
        // The new edge between the halves bends when the edges beside it do.
        val divider = leftBend + rightBend
        return Quad(
            at(from, 0.0),
            at(to, 0.0),
            at(to, 1.0),
            at(from, 1.0),
            topBend = inner(topBend) { at(between(it), 0.0) },
            rightBend = if (to == 1.0) rightBend else inner(divider) { at(to, it) },
            bottomBend = inner(bottomBend) { at(between(1 - it), 1.0) },
            leftBend = if (from == 0.0) leftBend else inner(divider) { at(from, 1 - it) },
        )
    }
    val left = half(0.0, MIDDLE)
    val right = half(MIDDLE, 1.0)
    return (left to right).takeIf { left.isValid() && right.isValid() }
}

/** For a quad with proper corners: whether its curves give a page without folds inside the photo. */
internal fun Quad.hasUsableCurves(): Boolean = (0 until Quad.SIDES).all(::hasOrderedEdge) && isUnfolded()

private fun Quad.hasOrderedEdge(index: Int): Boolean {
    val points = edge(index).points
    val alongs = listOf(0.0) + points.map { it.along } + 1.0
    return points.all { abs(it.inward) <= MAX_OFFSET } && alongs.zipWithNext().all { (a, b) -> b - a >= MIN_STEP }
}

private fun Quad.isUnfolded(): Boolean {
    val map = pageMap()
    val out = DoubleArray(2)
    val grid =
        List(CHECK_CELLS + 1) { row ->
            List(CHECK_CELLS + 1) { column ->
                map.map(column.toDouble() / CHECK_CELLS, row.toDouble() / CHECK_CELLS, out)
                Point(out[0], out[1])
            }
        }
    val range = -SLACK..1 + SLACK
    if (!grid.all { row -> row.all { it.x in range && it.y in range } }) return false

    fun turnsRight(
        a: Point,
        b: Point,
        c: Point,
    ) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x) > 0
    return (0 until CHECK_CELLS).all { row ->
        (0 until CHECK_CELLS).all { column ->
            val cell =
                listOf(grid[row][column], grid[row][column + 1], grid[row + 1][column + 1], grid[row + 1][column])
            // All four triangles, so that the answer is the same for every turn of the page.
            cell.indices.all { turnsRight(cell[it], cell[(it + 1) % cell.size], cell[(it + 2) % cell.size]) }
        }
    }
}
