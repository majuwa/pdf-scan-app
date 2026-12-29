package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.imaging.CHANNEL_MAX
import kotlin.math.floor
import kotlin.math.roundToInt

private const val GRID = 8
private const val LEVELS = CHANNEL_MAX + 1

/**
 * Contrast limited adaptive histogram equalisation of grey values (0..255) in a grid of 8 x 8
 * tiles. [clip] limits each histogram bin to that multiple of the mean.
 */
internal fun clahe(
    grey: IntArray,
    width: Int,
    height: Int,
    clip: Double,
): IntArray {
    val columns = minOf(GRID, width)
    val rows = minOf(GRID, height)
    val maps =
        Array(rows * columns) { tile ->
            val column = tile % columns
            val row = tile / columns
            val counts = IntArray(LEVELS)
            for (y in row * height / rows until (row + 1) * height / rows) {
                for (x in column * width / columns until (column + 1) * width / columns) counts[grey[y * width + x]]++
            }
            mapping(counts, clip)
        }
    val across = Array(width) { Blend.of(it, width, columns) }
    return IntArray(grey.size) { index ->
        val x = across[index % width]
        val y = Blend.of(index / width, height, rows)
        val value = grey[index]

        fun row(tileRow: Int) =
            maps[tileRow * columns + x.low][value] * (1 - x.part) + maps[tileRow * columns + x.high][value] * x.part
        (row(y.low) * (1 - y.part) + row(y.high) * y.part).roundToInt()
    }
}

/** The two tiles whose centres lie around a pixel, and how far it is towards the second. */
private class Blend(
    val low: Int,
    val high: Int,
    val part: Double,
) {
    companion object {
        fun of(
            position: Int,
            length: Int,
            tiles: Int,
        ): Blend {
            val place = ((position + 0.5) * tiles / length - 0.5).coerceIn(0.0, tiles - 1.0)
            val low = floor(place).toInt()
            return Blend(low, (low + 1).coerceAtMost(tiles - 1), place - low)
        }
    }
}

private fun mapping(
    counts: IntArray,
    clip: Double,
): IntArray {
    val total = counts.sum()
    val limit = maxOf(1, (clip * total / LEVELS).toInt())
    var excess = 0
    for (level in 0 until LEVELS) {
        if (counts[level] > limit) {
            excess += counts[level] - limit
            counts[level] = limit
        }
    }
    var sum = 0
    return IntArray(LEVELS) { level ->
        // The clipped counts are spread evenly over all levels.
        sum += counts[level]
        val spread = excess.toLong() * (level + 1) / LEVELS
        ((sum + spread) * CHANNEL_MAX / maxOf(1, total)).toInt().coerceIn(0, CHANNEL_MAX)
    }
}
