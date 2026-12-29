package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.roundToInt
import de.majuwa.android.pdfscan.imaging.PaperThresholds as Limits

internal const val CHANNELS = 3

/**
 * One tile of the analysis image. [u] and [v] are its centre as fractions of the page,
 * [colour] is the red, green and blue percentile, [spread] is the distance between the
 * 90th and 50th luma percentile.
 */
internal class Tile(
    val u: Double,
    val v: Double,
    val colour: DoubleArray,
    val spread: Double,
) {
    val luma: Double = luma(colour[0], colour[1], colour[2])
}

internal fun luma(
    red: Double,
    green: Double,
    blue: Double,
): Double = 0.299 * red + 0.587 * green + 0.114 * blue

/** The value at [fraction] (0..1) of an ascending array. */
internal fun DoubleArray.percentile(fraction: Double): Double = this[(fraction * (size - 1)).roundToInt()]

/** The tile statistics of a page image; the last tile of a row or column takes the remaining pixels. */
internal class TileGrid(
    val columns: Int,
    val rows: Int,
    val tiles: List<Tile>,
) {
    /** Which tiles look like blank paper, row by row. */
    fun paperCandidates(): BooleanArray {
        val brightest =
            tiles
                .sortedByDescending { it.luma }
                .take((tiles.size * Limits.BRIGHTEST_SHARE).toInt().coerceAtLeast(1))
        val reference =
            DoubleArray(CHANNELS) { channel ->
                brightest.map { it.colour[channel] }.toDoubleArray().median()
            }
        return withoutSteps(BooleanArray(tiles.size) { isPaper(it, reference) })
    }

    private fun isPaper(
        index: Int,
        reference: DoubleArray,
    ): Boolean {
        val tile = tiles[index]
        return tile.luma >= Limits.MIN_LUMA &&
            tile.spread <= Limits.MAX_BRIGHT_SPREAD &&
            tile.luma >= Limits.MIN_SHARE_OF_SURROUNDINGS * surroundingLuma(index) &&
            hasColourOf(tile.colour, reference)
    }

    private fun surroundingLuma(index: Int): Double {
        val column = index % columns
        val row = index / columns
        val radius = Limits.SURROUNDINGS_RADIUS
        val columnRange = maxOf(0, column - radius)..minOf(columns - 1, column + radius)
        val rowRange = maxOf(0, row - radius)..minOf(rows - 1, row + radius)
        val lumas = DoubleArray(columnRange.count() * rowRange.count())
        var i = 0
        for (y in rowRange) {
            for (x in columnRange) lumas[i++] = tiles[y * columns + x].luma
        }
        lumas.sort()
        return lumas.percentile(Limits.SURROUNDINGS_PERCENTILE)
    }

    private fun hasColourOf(
        colour: DoubleArray,
        reference: DoubleArray,
    ): Boolean {
        val (red, green, blue) = colour
        val (referenceRed, referenceGreen, referenceBlue) = reference
        // A tile that passed the luma limit, or the reference of bright tiles, can still lack green.
        if (green <= 0 || referenceGreen <= 0) return false
        return abs(red / green - referenceRed / referenceGreen) <= Limits.MAX_RATIO_DIFFERENCE &&
            abs(blue / green - referenceBlue / referenceGreen) <= Limits.MAX_RATIO_DIFFERENCE
    }

    companion object {
        /** Measures the tiles of an image of [width] x [height] ARGB pixels. */
        fun of(
            pixels: IntArray,
            width: Int,
            height: Int,
        ): TileGrid {
            require(width > 0 && height > 0 && pixels.size >= width * height) { "Size does not match the pixels" }
            val columns = maxOf(1, width / Limits.TILE_SIZE)
            val rows = maxOf(1, height / Limits.TILE_SIZE)

            fun start(
                index: Int,
                count: Int,
                length: Int,
            ) = if (index == count) length else index * Limits.TILE_SIZE

            val tiles =
                List(columns * rows) { index ->
                    val column = index % columns
                    val row = index / columns
                    measure(
                        pixels,
                        width,
                        height,
                        start(column, columns, width) until start(column + 1, columns, width),
                        start(row, rows, height) until start(row + 1, rows, height),
                    )
                }
            return TileGrid(columns, rows, tiles)
        }

        private fun measure(
            pixels: IntArray,
            width: Int,
            height: Int,
            xs: IntRange,
            ys: IntRange,
        ): Tile {
            val count = xs.count() * ys.count()
            val reds = DoubleArray(count)
            val greens = DoubleArray(count)
            val blues = DoubleArray(count)
            val lumas = DoubleArray(count)
            var i = 0
            for (y in ys) {
                for (x in xs) {
                    val pixel = pixels[y * width + x]
                    reds[i] = red(pixel) / CHANNEL_MAX.toDouble()
                    greens[i] = green(pixel) / CHANNEL_MAX.toDouble()
                    blues[i] = blue(pixel) / CHANNEL_MAX.toDouble()
                    lumas[i] = luma(reds[i], greens[i], blues[i])
                    i++
                }
            }
            val channels = listOf(reds, greens, blues).onEach { it.sort() }
            lumas.sort()
            return Tile(
                u = (xs.first + xs.last + 1) / 2.0 / width,
                v = (ys.first + ys.last + 1) / 2.0 / height,
                colour = DoubleArray(CHANNELS) { channels[it].percentile(Limits.TILE_PERCENTILE) },
                spread = lumas.percentile(0.9) - lumas.percentile(0.5),
            )
        }
    }
}
