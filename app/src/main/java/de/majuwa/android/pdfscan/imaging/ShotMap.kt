package de.majuwa.android.pdfscan.imaging

/** Step of the difference quotient with which a map is continued beyond the page. */
private const val EDGE_STEP = 1e-3

/** This map, continued linearly from the edge of the page to places slightly outside it. */
fun PageMap.extended(): PageMap {
    val inner = this
    return PageMap { u, v, out ->
        val cu = u.coerceIn(0.0, 1.0)
        val cv = v.coerceIn(0.0, 1.0)
        if (cu == u && cv == v) {
            inner.map(u, v, out)
        } else {
            val stepU = if (cu > 0.5) -EDGE_STEP else EDGE_STEP
            val stepV = if (cv > 0.5) -EDGE_STEP else EDGE_STEP
            inner.map(cu + stepU, cv, out)
            val alongU = out[0] to out[1]
            inner.map(cu, cv + stepV, out)
            val alongV = out[0] to out[1]
            inner.map(cu, cv, out)
            val x = out[0]
            val y = out[1]
            out[0] = x + (alongU.first - x) / stepU * (u - cu) + (alongV.first - x) / stepV * (v - cv)
            out[1] = y + (alongU.second - y) / stepU * (u - cu) + (alongV.second - y) / stepV * (v - cv)
        }
    }
}

/** Offsets at the nodes of a coarse grid over the page, bilinear in between. */
class OffsetGrid(
    private val xs: DoubleArray,
    private val ys: DoubleArray,
) {
    /** Adds the offset at the page position [u], [v] to [out]. */
    fun add(
        u: Double,
        v: Double,
        out: DoubleArray,
    ) {
        val x = u.coerceIn(0.0, 1.0) * (COLUMNS - 1)
        val y = v.coerceIn(0.0, 1.0) * (ROWS - 1)
        val column = minOf(x.toInt(), COLUMNS - 2)
        val row = minOf(y.toInt(), ROWS - 2)
        val fx = x - column
        val fy = y - row
        val corner = row * COLUMNS + column

        fun read(values: DoubleArray): Double {
            val above = values[corner] + (values[corner + 1] - values[corner]) * fx
            val below = values[corner + COLUMNS] + (values[corner + COLUMNS + 1] - values[corner + COLUMNS]) * fx
            return above + (below - above) * fy
        }
        out[0] += read(xs)
        out[1] += read(ys)
    }

    companion object {
        const val COLUMNS = MergeThresholds.GRID_COLUMNS
        const val ROWS = MergeThresholds.GRID_ROWS
    }
}

/**
 * The map from the page into a further shot: where [start] points, corrected by [transform] in the
 * pixels of a photo of [width] x [height], then moved by the small offsets of [grids] (in the same
 * pixels).
 */
class ShotMap(
    private val start: PageMap,
    private val width: Int,
    private val height: Int,
    private val transform: Projective = Projective.IDENTITY,
    private val grids: List<OffsetGrid> = emptyList(),
) : PageMap {
    override fun map(
        u: Double,
        v: Double,
        out: DoubleArray,
    ) {
        start.map(u, v, out)
        transform.apply(out[0] * width, out[1] * height, out)
        for (grid in grids) grid.add(u, v, out)
        out[0] /= width
        out[1] /= height
    }

    /** This map with [correction] applied to the photo positions that it gives. */
    fun corrected(correction: Projective): ShotMap = ShotMap(start, width, height, correction.after(transform), grids)

    /** This map with the offsets of [grid] on top. */
    fun moved(grid: OffsetGrid): ShotMap = ShotMap(start, width, height, transform, grids + grid)
}
