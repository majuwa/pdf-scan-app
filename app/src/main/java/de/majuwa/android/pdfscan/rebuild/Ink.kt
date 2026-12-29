package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

internal const val WHITE = 0xFFFFFF or (0xFF shl 24)

/** A rectangle of pixels; [right] and [bottom] are the first ones outside. */
internal data class Rect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Int get() = width * height

    fun holds(
        x: Int,
        y: Int,
    ): Boolean = x in left until right && y in top until bottom

    /** The place of a pixel of this rectangle in an array of its pixels, row by row. */
    fun index(
        x: Int,
        y: Int,
    ): Int = (y - top) * width + x - left

    fun overlapArea(other: Rect): Int =
        maxOf(0, minOf(right, other.right) - maxOf(left, other.left)) *
            maxOf(0, minOf(bottom, other.bottom) - maxOf(top, other.top))
}

/** Rec. 601 luma, 0..255. */
internal fun luma(argb: Int): Int =
    (299 * (argb shr 16 and 0xFF) + 587 * (argb shr 8 and 0xFF) + 114 * (argb and 0xFF)) / 1000

/** The spread of the channels, 0..255. */
internal fun chroma(argb: Int): Int {
    val red = argb shr 16 and 0xFF
    val green = argb shr 8 and 0xFF
    val blue = argb and 0xFF
    return maxOf(red, green, blue) - minOf(red, green, blue)
}

internal fun isInk(argb: Int): Boolean = luma(argb) < Limits.INK_LUMA || chroma(argb) > Limits.INK_CHROMA

/** The middle value, or the mean of the two middle ones; [values] is not empty. */
internal fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}
