package de.majuwa.android.pdfscan.fill

import de.majuwa.android.pdfscan.imaging.CHANNELS
import de.majuwa.android.pdfscan.imaging.CHANNEL_MAX
import de.majuwa.android.pdfscan.imaging.basis
import de.majuwa.android.pdfscan.imaging.evaluate
import de.majuwa.android.pdfscan.imaging.luma
import de.majuwa.android.pdfscan.imaging.opaque
import de.majuwa.android.pdfscan.text.Box
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import de.majuwa.android.pdfscan.fill.FillThresholds as Limits

private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

internal val LUMA_WEIGHTS = doubleArrayOf(0.299, 0.587, 0.114)

internal fun channelOf(
    argb: Int,
    channel: Int,
): Int =
    when (channel) {
        0 -> argb shr RED_SHIFT
        1 -> argb shr GREEN_SHIFT
        else -> argb
    } and CHANNEL_MAX

/**
 * One glare spot to cover with the colour of its surroundings: a plane of colour, so that it cannot
 * draw an object. [covered] is filled completely; around it the fill fades out over [featherX] and
 * [featherY]. All places are fractions of the page, so a patch applies at any size.
 */
class FillPatch internal constructor(
    private val covered: List<Box>,
    private val featherX: Double,
    private val featherY: Double,
    private val coefficients: List<DoubleArray>,
    private val lower: DoubleArray,
    private val upper: DoubleArray,
    private val grain: Double,
) {
    /** Everything that [apply] can change is in here. */
    val area: Box =
        Box(
            (covered.minOf { it.left } - featherX).coerceAtLeast(0.0),
            (covered.minOf { it.top } - featherY).coerceAtLeast(0.0),
            (covered.maxOf { it.right } + featherX).coerceAtMost(1.0),
            (covered.maxOf { it.bottom } + featherY).coerceAtMost(1.0),
        )

    /**
     * Covers the spot in the rows [firstRow] until `firstRow + rowCount` of a page of [pageWidth] x
     * [pageHeight] pixels in place; [pixels] starts with the first of these rows. A pixel that is
     * darker than the surroundings stays, whatever it is.
     */
    fun apply(
        pixels: IntArray,
        pageWidth: Int,
        pageHeight: Int,
        firstRow: Int,
        rowCount: Int,
    ) {
        val top = maxOf(firstRow, floor(area.top * pageHeight).toInt())
        val bottom = minOf(firstRow + rowCount, ceil(area.bottom * pageHeight).toInt())
        val left = floor(area.left * pageWidth).toInt().coerceAtLeast(0)
        val right = ceil(area.right * pageWidth).toInt().coerceAtMost(pageWidth)
        for (y in top until bottom) {
            val v = (y + 0.5) / pageHeight
            for (x in left until right) {
                val u = (x + 0.5) / pageWidth
                val weight = weight(u, v)
                if (weight <= 0) continue
                val index = (y - firstRow) * pageWidth + x
                pixels[index] = filled(pixels[index], u, v, weight, noise(x, y) * grain)
            }
        }
    }

    private fun filled(
        pixel: Int,
        u: Double,
        v: Double,
        weight: Double,
        noise: Double,
    ): Int {
        val terms = basis(u, v)
        val plane = DoubleArray(CHANNELS) { evaluate(coefficients[it], terms).coerceIn(lower[it], upper[it]) }
        val old = DoubleArray(CHANNELS) { channelOf(pixel, it) / CHANNEL_MAX.toDouble() }
        if (luma(old[0], old[1], old[2]) < luma(plane[0], plane[1], plane[2]) - Limits.MAX_DARKER_PIXEL) return pixel
        val new =
            IntArray(CHANNELS) {
                val fill = (plane[it] + noise).coerceIn(0.0, 1.0)
                ((old[it] + (fill - old[it]) * weight) * CHANNEL_MAX).roundToInt()
            }
        return opaque(new[0], new[1], new[2])
    }

    /** 1 on the covered parts, falling to 0 over the feather around them. */
    private fun weight(
        u: Double,
        v: Double,
    ): Double {
        val distance =
            covered.minOf {
                val across = maxOf(it.left - u, u - it.right, 0.0) / featherX
                val down = maxOf(it.top - v, v - it.bottom, 0.0) / featherY
                maxOf(across, down)
            }
        return 1 - distance
    }
}

private const val X_FACTOR = 374761393
private const val Y_FACTOR = 668265263
private const val MIX_FACTOR = 1274126177
private const val MIX_SHIFT = 13
private const val NOISE_STEPS = 1024

/** A value from -1 to 1 that depends only on the place, so that each rendering is the same. */
private fun noise(
    x: Int,
    y: Int,
): Double {
    var hash = x * X_FACTOR + y * Y_FACTOR
    hash = (hash xor (hash ushr MIX_SHIFT)) * MIX_FACTOR
    return (hash ushr MIX_SHIFT and (NOISE_STEPS - 1)) / (NOISE_STEPS / 2.0) - 1
}
