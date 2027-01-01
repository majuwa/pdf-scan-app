package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.roundToInt
import de.majuwa.android.pdfscan.imaging.FrameThresholds as Limits

private const val LEVELS = 256
private const val BYTE = 0xFF

/** The brightness of a camera frame, one byte per pixel, row by row. */
class LumaFrame(
    val values: ByteArray,
    val width: Int,
    val height: Int,
) {
    init {
        require(width > 0 && height > 0 && values.size >= width * height) { "Size does not match the values" }
    }
}

/** What a frame shows of the two faults that can be seen in one picture. */
data class FrameState(
    val glare: Boolean,
    val blurred: Boolean,
)

/** What both rules need to know about one tile. [sharpness] is null without enough contrast. */
private class FrameTile(
    val clippedShare: Double,
    val sharpness: Double?,
)

/**
 * A quick look at a camera frame for the live hints. Only the middle of the frame counts, in square
 * tiles. A clipped spot in a picture that is not clipped around it is glare. The print is blurred
 * when the steepest steps between neighbouring pixels are only a small share of the contrast, which
 * does not depend on what is printed.
 */
object FrameCheck {
    fun check(frame: LumaFrame): FrameState {
        val left = (frame.width * Limits.MARGIN).toInt()
        val top = (frame.height * Limits.MARGIN).toInt()
        val columns = (frame.width - 2 * left) / Limits.TILE
        val rows = (frame.height - 2 * top) / Limits.TILE
        if (columns <= 0 || rows <= 0) return FrameState(glare = false, blurred = false)
        val tiles =
            List(columns * rows) {
                measure(frame, left + it % columns * Limits.TILE, top + it / columns * Limits.TILE)
            }
        return FrameState(glare = hasGlare(tiles, columns, rows), blurred = isBlurred(tiles))
    }

    private fun hasGlare(
        tiles: List<FrameTile>,
        columns: Int,
        rows: Int,
    ): Boolean {
        val clipped = BooleanArray(tiles.size) { tiles[it].clippedShare >= Limits.MIN_CLIPPED_SHARE }
        val spots =
            groups(clipped, columns, rows).filter { group ->
                if (group.size < Limits.MIN_SPOT_TILES) return@filter false
                val near = around(group, clipped, columns, rows, Limits.AROUND_RADIUS)
                near.isNotEmpty() &&
                    near.map { tiles[it].clippedShare }.toDoubleArray().median() <= Limits.MAX_CLIPPED_AROUND
            }
        val covered = spots.sumOf { it.size }
        return covered > 0 && covered <= Limits.MAX_GLARE_SHARE * tiles.size
    }

    private fun isBlurred(tiles: List<FrameTile>): Boolean {
        val sharpness = tiles.mapNotNull { it.sharpness }
        return sharpness.size >= Limits.MIN_EDGE_TILES &&
            sharpness.toDoubleArray().median() < Limits.SHARP_FROM
    }

    private fun measure(
        frame: LumaFrame,
        left: Int,
        top: Int,
    ): FrameTile {
        val levels = IntArray(LEVELS)
        val steps = IntArray(LEVELS)
        val last = Limits.TILE - 1
        for (y in 0..last) {
            val row = (top + y) * frame.width + left
            for (x in 0..last) {
                val value = frame.values[row + x].toInt() and BYTE
                levels[value]++
                if (x < last) steps[abs(value - (frame.values[row + x + 1].toInt() and BYTE))]++
                if (y < last) steps[abs(value - (frame.values[row + x + frame.width].toInt() and BYTE))]++
            }
        }
        val pixels = Limits.TILE * Limits.TILE
        val clipped = (Limits.CLIPPED_LEVEL until LEVELS).sumOf { levels[it] }
        val contrast = percentile(levels, Limits.BRIGHT_PERCENTILE) - percentile(levels, Limits.DARK_PERCENTILE)
        val sharpness =
            if (contrast < Limits.MIN_CONTRAST) {
                null
            } else {
                percentile(steps, Limits.STEP_PERCENTILE).toDouble() / contrast
            }
        return FrameTile(clipped.toDouble() / pixels, sharpness)
    }

    /** The value at [fraction] (0..1) of the values that a histogram counts. */
    private fun percentile(
        histogram: IntArray,
        fraction: Double,
    ): Int {
        val wanted = (fraction * (histogram.sum() - 1)).roundToInt()
        var seen = 0
        return histogram.indices.first {
            seen += histogram[it]
            seen > wanted
        }
    }
}
