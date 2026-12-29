package de.majuwa.android.pdfscan.imaging

import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

private const val UNKNOWNS = 8
private const val SAMPLE = 4

/** A perspective transform of the plane, as a 3x3 matrix row by row. */
class Projective(
    private val m: DoubleArray,
) {
    fun apply(
        x: Double,
        y: Double,
        out: DoubleArray,
    ) {
        val w = m[6] * x + m[7] * y + m[8]
        out[0] = (m[0] * x + m[1] * y + m[2]) / w
        out[1] = (m[3] * x + m[4] * y + m[5]) / w
    }

    fun apply(point: Point): Point {
        val out = DoubleArray(2)
        apply(point.x, point.y, out)
        return Point(out[0], out[1])
    }

    /** This transform applied after [first]. */
    fun after(first: Projective): Projective =
        Projective(
            DoubleArray(9) { i ->
                val row = i / 3
                val column = i % 3
                m[row * 3] * first.m[column] +
                    m[row * 3 + 1] * first.m[3 + column] +
                    m[row * 3 + 2] * first.m[6 + column]
            },
        )

    companion object {
        val IDENTITY = Projective(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        /**
         * The transform that takes [from] to [to] with the least squared error, or null when the
         * points do not determine one.
         */
        fun fit(
            from: List<Point>,
            to: List<Point>,
        ): Projective? {
            require(from.size == to.size) { "Unequal numbers of points" }
            if (from.size < SAMPLE) return null
            val source = Normalisation.of(from)
            val target = Normalisation.of(to)
            // The normal equations of the eight unknowns; the last column is the right-hand side.
            val matrix = Array(UNKNOWNS) { DoubleArray(UNKNOWNS + 1) }
            for (i in from.indices) {
                val s = source.apply(from[i])
                val t = target.apply(to[i])
                add(matrix, doubleArrayOf(s.x, s.y, 1.0, 0.0, 0.0, 0.0, -s.x * t.x, -s.y * t.x), t.x)
                add(matrix, doubleArrayOf(0.0, 0.0, 0.0, s.x, s.y, 1.0, -s.x * t.y, -s.y * t.y), t.y)
            }
            val solved = solve(matrix) ?: return null
            val normalised = Projective(DoubleArray(9) { if (it < UNKNOWNS) solved[it] else 1.0 })
            return target.inverse().after(normalised).after(source.matrix())
        }

        private fun add(
            matrix: Array<DoubleArray>,
            row: DoubleArray,
            value: Double,
        ) {
            for (i in 0 until UNKNOWNS) {
                for (j in 0 until UNKNOWNS) matrix[i][j] += row[i] * row[j]
                matrix[i][UNKNOWNS] += row[i] * value
            }
        }
    }
}

/** Moves points to their centre and scales them to a mean distance of √2, for a stable solution. */
private class Normalisation(
    private val x: Double,
    private val y: Double,
    private val scale: Double,
) {
    fun apply(point: Point) = Point((point.x - x) * scale, (point.y - y) * scale)

    fun matrix() = Projective(doubleArrayOf(scale, 0.0, -x * scale, 0.0, scale, -y * scale, 0.0, 0.0, 1.0))

    fun inverse() = Projective(doubleArrayOf(1 / scale, 0.0, x, 0.0, 1 / scale, y, 0.0, 0.0, 1.0))

    companion object {
        fun of(points: List<Point>): Normalisation {
            val x = points.sumOf { it.x } / points.size
            val y = points.sumOf { it.y } / points.size
            val distance = points.sumOf { hypot(it.x - x, it.y - y) } / points.size
            return Normalisation(x, y, if (distance > 0) sqrt(2.0) / distance else 1.0)
        }
    }
}

/** A transform and how many of the point pairs it holds for. */
class RobustFit(
    val transform: Projective,
    val inliers: Int,
)

/**
 * The transform that most of the pairs agree on (RANSAC), then fitted to all of those. A pair
 * agrees when it is off by at most [limit]. The seed is fixed, so that equal input gives equal
 * results. Null when no four pairs determine a transform.
 */
fun robustProjective(
    from: List<Point>,
    to: List<Point>,
    limit: Double,
): RobustFit? {
    if (from.size < SAMPLE) return null
    val random = Random(MergeThresholds.RANSAC_SEED)

    fun agreeing(transform: Projective) =
        from.indices.filter {
            val moved = transform.apply(from[it])
            hypot(moved.x - to[it].x, moved.y - to[it].y) <= limit
        }
    var best = emptyList<Int>()
    repeat(MergeThresholds.RANSAC_ROUNDS) {
        val chosen = mutableSetOf<Int>()
        while (chosen.size < SAMPLE) chosen += random.nextInt(from.size)
        val transform = Projective.fit(chosen.map { from[it] }, chosen.map { to[it] })
        if (transform != null) {
            val inliers = agreeing(transform)
            if (inliers.size > best.size) best = inliers
        }
    }
    val transform = Projective.fit(best.map { from[it] }, best.map { to[it] }) ?: return null
    return RobustFit(transform, agreeing(transform).size)
}
