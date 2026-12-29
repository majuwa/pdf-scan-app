package de.majuwa.android.pdfscan.imaging

import de.majuwa.android.pdfscan.imaging.GlareThresholds as Limits

/** The dark floor and the brightness of one tile per channel. */
private class Range(
    val floor: DoubleArray,
    val bright: DoubleArray,
)

/** Where a column or row of output pixels lies: its tile and the position inside it, 0..1. */
private class Position(
    val tile: IntArray,
    val fraction: DoubleArray,
)

/**
 * Lowers mild sheen inside a glare mask. Glare adds light, so a value is subtracted: what the dark
 * floor of a tile and its brightness both lie above those of the clean page around the area. Nothing
 * gets darker than the clean floor, clipped pixels and pixels outside the mask stay as they are, and
 * the value falls to nothing towards the border of the mask.
 */
class SheenReduction private constructor(
    private val mask: GlareMask,
    /** Per channel the value (0..255) to subtract at every tile corner. */
    private val corners: List<DoubleArray>,
    /** Per channel the value (0..255) below which nothing goes, per tile. */
    private val floors: List<DoubleArray>,
) {
    /**
     * Changes the rows [firstRow] until `firstRow + rowCount` of a page of [pageWidth] x [pageHeight]
     * pixels in place; [pixels] starts with the first of these rows.
     */
    fun apply(
        pixels: IntArray,
        pageWidth: Int,
        pageHeight: Int,
        firstRow: Int,
        rowCount: Int,
    ) {
        require(pixels.size >= pageWidth * rowCount) { "Band too small" }
        val xs = positions(0, pageWidth, pageWidth, mask.columns, mask::xEdge)
        val ys = positions(firstRow, rowCount, pageHeight, mask.rows, mask::yEdge)
        for (row in 0 until rowCount) {
            for (x in 0 until pageWidth) {
                val tile = ys.tile[row] * mask.columns + xs.tile[x]
                if (mask.tiles[tile]) {
                    val i = row * pageWidth + x
                    pixels[i] = reduced(pixels[i], tile, xs.fraction[x], ys.fraction[row])
                }
            }
        }
    }

    private fun reduced(
        pixel: Int,
        tile: Int,
        fx: Double,
        fy: Double,
    ): Int {
        val values = intArrayOf(red(pixel), green(pixel), blue(pixel))
        if (values.any { it >= Limits.CLIPPED_CHANNEL }) return pixel
        val corner = tile / mask.columns * (mask.columns + 1) + tile % mask.columns
        val below = corner + mask.columns + 1
        for (channel in 0 until CHANNELS) {
            val c = corners[channel]
            val above = c[corner] + (c[corner + 1] - c[corner]) * fx
            val lower = c[below] + (c[below + 1] - c[below]) * fx
            val excess = above + (lower - above) * fy
            val lowest = minOf(values[channel].toDouble(), floors[channel][tile])
            values[channel] = (maxOf(values[channel] - excess, lowest) + 0.5).toInt()
        }
        return opaque(values[0], values[1], values[2])
    }

    private fun positions(
        first: Int,
        count: Int,
        length: Int,
        tiles: Int,
        edge: (Int) -> Double,
    ): Position {
        val position = Position(IntArray(count), DoubleArray(count))
        var tile = 0
        for (i in 0 until count) {
            val at = (first + i + 0.5) / length
            while (tile < tiles - 1 && at >= edge(tile + 1)) tile++
            position.tile[i] = tile
            position.fraction[i] = (at - edge(tile)) / (edge(tile + 1) - edge(tile))
        }
        return position
    }

    companion object {
        /** The reduction for [mask], measured on the analysis image from which the mask came. */
        fun of(
            pixels: IntArray,
            mask: GlareMask,
        ): SheenReduction {
            val excess = List(mask.tiles.size) { DoubleArray(CHANNELS) }
            val floors = List(CHANNELS) { DoubleArray(mask.tiles.size) }
            groups(mask.tiles, mask.columns, mask.rows).forEach { group ->
                val around = around(group, mask.tiles, mask.columns, mask.rows, Limits.CLEAN_RADIUS)
                if (around.isEmpty()) return@forEach
                val clean = around.map { range(pixels, mask, it) }
                // A low percentile: many tiles of a page hold no print, and their floor is the paper.
                val floor =
                    DoubleArray(CHANNELS) { c ->
                        val floorsAround = clean.map { it.floor[c] }.toDoubleArray().also { it.sort() }
                        floorsAround.percentile(Limits.CLEAN_FLOOR_PERCENTILE)
                    }
                val bright = DoubleArray(CHANNELS) { c -> clean.map { it.bright[c] }.toDoubleArray().median() }
                group.forEach { tile ->
                    val own = range(pixels, mask, tile)
                    for (c in 0 until CHANNELS) {
                        excess[tile][c] =
                            minOf(own.floor[c] - floor[c], own.bright[c] - bright[c])
                                .coerceIn(0.0, Limits.MAX_SHEEN * CHANNEL_MAX)
                        floors[c][tile] = floor[c]
                    }
                }
            }
            return SheenReduction(mask, List(CHANNELS) { corners(mask, excess, it) }, floors)
        }

        /** The mean of the tiles at each corner, and zero where one of them is outside the mask. */
        private fun corners(
            mask: GlareMask,
            excess: List<DoubleArray>,
            channel: Int,
        ): DoubleArray {
            val stride = mask.columns + 1
            return DoubleArray(stride * (mask.rows + 1)) { corner ->
                val column = corner % stride
                val row = corner / stride
                var sum = 0.0
                var count = 0
                var inside = true
                for (y in maxOf(0, row - 1)..minOf(mask.rows - 1, row)) {
                    for (x in maxOf(0, column - 1)..minOf(mask.columns - 1, column)) {
                        val tile = y * mask.columns + x
                        inside = inside && mask.tiles[tile]
                        sum += excess[tile][channel]
                        count++
                    }
                }
                if (inside) sum / count else 0.0
            }
        }

        private fun range(
            pixels: IntArray,
            mask: GlareMask,
            tile: Int,
        ): Range {
            val indices = tilePixels(mask, tile)
            val channels =
                listOf(::red, ::green, ::blue).map { channel ->
                    DoubleArray(indices.size) { channel(pixels[indices[it]]).toDouble() }.also { it.sort() }
                }
            return Range(
                floor = DoubleArray(CHANNELS) { channels[it].percentile(Limits.FLOOR_PERCENTILE) },
                bright = DoubleArray(CHANNELS) { channels[it].percentile(Limits.BRIGHT_PERCENTILE) },
            )
        }
    }
}
