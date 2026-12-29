package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.roundToInt
import de.majuwa.android.pdfscan.imaging.GlareThresholds as Limits

/** Tiles from the centre of a border tile outwards and inwards that a crossing covers. */
private const val OUTWARDS = 2
private const val INWARDS = 1

/**
 * Whether the border of a masked group is soft, as that of glare is, and unlike that of a printed
 * box or stripe. The border is crossed from each of its tiles, and along each crossing the brightness
 * of the paper is followed.
 */
internal fun hasSoftBorder(
    pixels: IntArray,
    mask: GlareMask,
    group: List<Int>,
): Boolean {
    val crossings =
        group.flatMap { tile ->
            directionsOut(mask, tile).mapNotNull { (dx, dy) -> isSharp(profile(pixels, mask, tile, dx, dy)) }
        }
    return crossings.count { it } <= Limits.MAX_SHARP_SHARE * crossings.size
}

/** Whether the brightness steps along a crossing, or null when it hardly changes. */
private fun isSharp(profile: DoubleArray): Boolean? {
    val change = profile.max() - profile.min()
    if (change < Limits.MIN_BORDER_CHANGE) return null
    return largestStep(profile, change) >= Limits.SHARP_STEP_SHARE * change
}

/** The sides of [tile] on which the page goes on outside the mask. */
private fun directionsOut(
    mask: GlareMask,
    tile: Int,
): List<Pair<Int, Int>> =
    listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).filter { (dx, dy) ->
        val column = tile % mask.columns + dx
        val row = tile / mask.columns + dy
        column in 0 until mask.columns && row in 0 until mask.rows && !mask.tiles[row * mask.columns + column]
    }

private fun largestStep(
    profile: DoubleArray,
    change: Double,
): Double =
    (0 until profile.size - Limits.STEP_PIXELS).maxOfOrNull { abs(profile[it + Limits.STEP_PIXELS] - profile[it]) }
        ?: change

/** The brightest luma around each point of the line that leaves [tile] towards [dx], [dy]. */
private fun profile(
    pixels: IntArray,
    mask: GlareMask,
    tile: Int,
    dx: Int,
    dy: Int,
): DoubleArray {
    val size = PaperThresholds.TILE_SIZE
    val x = (mask.xEdge(tile % mask.columns) * mask.width).roundToInt() + size / 2
    val y = (mask.yEdge(tile / mask.columns) * mask.height).roundToInt() + size / 2
    return DoubleArray((OUTWARDS + INWARDS) * size + 1) {
        val distance = it - INWARDS * size
        brightest(pixels, mask, x + dx * distance, y + dy * distance)
    }
}

private fun brightest(
    pixels: IntArray,
    mask: GlareMask,
    x: Int,
    y: Int,
): Double {
    var brightest = 0.0
    val window = -Limits.INK_WINDOW..Limits.INK_WINDOW
    for (row in window) {
        val atY = (y + row).coerceIn(0, mask.height - 1)
        for (column in window) {
            val atX = (x + column).coerceIn(0, mask.width - 1)
            brightest = maxOf(brightest, lumaOf(pixels[atY * mask.width + atX]))
        }
    }
    return brightest
}
