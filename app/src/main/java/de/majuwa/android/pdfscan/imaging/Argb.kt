package de.majuwa.android.pdfscan.imaging

internal const val OPAQUE = 0xFF shl 24
internal const val CHANNEL_MAX = 255

internal fun red(argb: Int): Int = argb shr 16 and CHANNEL_MAX

internal fun green(argb: Int): Int = argb shr 8 and CHANNEL_MAX

internal fun blue(argb: Int): Int = argb and CHANNEL_MAX

/** The colour of a not premultiplied pixel over a white background. */
internal fun onWhite(argb: Int): Int {
    val alpha = argb ushr 24

    fun blend(value: Int) = (value * alpha + CHANNEL_MAX * (CHANNEL_MAX - alpha) + CHANNEL_MAX / 2) / CHANNEL_MAX
    return opaque(blend(red(argb)), blend(green(argb)), blend(blue(argb)))
}

internal fun opaque(
    red: Int,
    green: Int,
    blue: Int,
): Int = OPAQUE or (red shl 16) or (green shl 8) or blue
