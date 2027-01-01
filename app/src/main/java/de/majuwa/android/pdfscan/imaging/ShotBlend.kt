package de.majuwa.android.pdfscan.imaging

import de.majuwa.android.pdfscan.imaging.MergeThresholds as Limits

/** Where a column or row of output pixels lies: its tile and the position inside it, 0..1. */
private class Positions(
    val tile: IntArray,
    val fraction: DoubleArray,
)

/**
 * Puts the tiles of further shots into the page, band by band. [labels] names the shot of every tile
 * (0 is the first one); [gains] adjusts the light of each further shot, per tile corner and channel.
 * The weight of a shot at a corner is the share of the tiles around it that carry its label; inside a
 * tile it is bilinear and then sharpened, so that two shots mix over a short way only.
 */
class ShotBlend internal constructor(
    private val grid: GlareMask,
    private val labels: IntArray,
    private val gains: List<DoubleArray>,
) {
    private val columns = grid.columns
    private val rows = grid.rows
    private val corners =
        List(gains.size + 1) { label ->
            DoubleArray((columns + 1) * (rows + 1)) { corner -> share(corner, label) }
        }

    /** The further shots, counted from 1, that have at least one tile. */
    val shots: List<Int> = (1..gains.size).filter { it in labels }

    private fun share(
        corner: Int,
        label: Int,
    ): Double {
        val column = corner % (columns + 1)
        val row = corner / (columns + 1)
        var found = 0
        var count = 0
        for (y in maxOf(0, row - 1)..minOf(rows - 1, row)) {
            for (x in maxOf(0, column - 1)..minOf(columns - 1, column)) {
                if (labels[y * columns + x] == label) found++
                count++
            }
        }
        return found.toDouble() / count
    }

    /** The part of the page where pixels of [shot] can show: its tiles and one around them. */
    fun window(shot: Int): PageRect {
        val tiles = labels.indices.filter { labels[it] == shot }
        require(tiles.isNotEmpty()) { "No tiles for shot $shot" }
        return PageRect(
            left = grid.xEdge(maxOf(0, tiles.minOf { it % columns } - 1)),
            top = grid.yEdge(maxOf(0, tiles.minOf { it / columns } - 1)),
            right = grid.xEdge(minOf(columns, tiles.maxOf { it % columns } + 2)),
            bottom = grid.yEdge(minOf(rows, tiles.maxOf { it / columns } + 2)),
        )
    }

    /**
     * Puts [shot] into the rows [firstRow] until `firstRow + rowCount` of a page of [pageWidth] x
     * [pageHeight] pixels. [page] and [other] start with the first of these rows; [other] is the page
     * rendered from that shot. Shots are put on one after the other, in their order.
     */
    fun apply(
        shot: Int,
        page: IntArray,
        other: IntArray,
        pageWidth: Int,
        pageHeight: Int,
        firstRow: Int,
        rowCount: Int,
    ) {
        require(page.size >= pageWidth * rowCount && other.size >= pageWidth * rowCount) { "Band too small" }
        val xs = positions(0, pageWidth, pageWidth, columns, grid::xEdge)
        val ys = positions(firstRow, rowCount, pageHeight, rows, grid::yEdge)
        for (row in 0 until rowCount) {
            for (x in 0 until pageWidth) {
                val corner = ys.tile[row] * (columns + 1) + xs.tile[x]
                val alpha = alpha(shot, corner, xs.fraction[x], ys.fraction[row])
                if (alpha > 0) {
                    val i = row * pageWidth + x
                    page[i] = mixed(page[i], other[i], alpha, gains[shot - 1], corner, xs.fraction[x], ys.fraction[row])
                }
            }
        }
    }

    /** The share of [shot] among itself and all shots before it at a place inside a tile. */
    internal fun alpha(
        shot: Int,
        corner: Int,
        fx: Double,
        fy: Double,
    ): Double {
        val own = weight(shot, corner, fx, fy)
        if (own <= 0) return 0.0
        var sum = own
        for (before in 0 until shot) sum += weight(before, corner, fx, fy)
        return own / sum
    }

    private fun weight(
        label: Int,
        corner: Int,
        fx: Double,
        fy: Double,
    ): Double {
        val share = bilinear(corners[label], corner, 1, 0, fx, fy)
        val t = ((share - Limits.SEAM_FROM) / (Limits.SEAM_TO - Limits.SEAM_FROM)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    private fun bilinear(
        values: DoubleArray,
        corner: Int,
        stride: Int,
        channel: Int,
        fx: Double,
        fy: Double,
    ): Double {
        val at = corner * stride + channel
        val below = at + (columns + 1) * stride
        val above = values[at] + (values[at + stride] - values[at]) * fx
        val lower = values[below] + (values[below + stride] - values[below]) * fx
        return above + (lower - above) * fy
    }

    private fun mixed(
        pixel: Int,
        other: Int,
        alpha: Double,
        gain: DoubleArray,
        corner: Int,
        fx: Double,
        fy: Double,
    ): Int {
        fun channel(
            from: Int,
            to: Int,
            index: Int,
        ): Int {
            val adjusted = minOf(to * bilinear(gain, corner, CHANNELS, index, fx, fy), CHANNEL_MAX.toDouble())
            return (from + (adjusted - from) * alpha + 0.5).toInt()
        }
        return opaque(
            channel(red(pixel), red(other), 0),
            channel(green(pixel), green(other), 1),
            channel(blue(pixel), blue(other), 2),
        )
    }

    private fun positions(
        first: Int,
        count: Int,
        length: Int,
        tiles: Int,
        edge: (Int) -> Double,
    ): Positions {
        val positions = Positions(IntArray(count), DoubleArray(count))
        var tile = 0
        for (i in 0 until count) {
            val at = (first + i + 0.5) / length
            while (tile < tiles - 1 && at >= edge(tile + 1)) tile++
            positions.tile[i] = tile
            positions.fraction[i] = (at - edge(tile)) / (edge(tile + 1) - edge(tile))
        }
        return positions
    }
}
