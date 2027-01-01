package de.majuwa.android.pdfscan.imaging

/** The limits of [FrameCheck] and [isTilted]. All are estimates and untuned. */
internal object FrameThresholds {
    /** The share of the width and of the height that is left out at each side. */
    const val MARGIN = 0.1
    const val TILE = 16

    const val CLIPPED_LEVEL = 250
    const val MIN_CLIPPED_SHARE = 0.6
    const val MIN_SPOT_TILES = 8
    const val AROUND_RADIUS = 2
    const val MAX_CLIPPED_AROUND = 0.2

    /** With more of the area in spots, the picture is overexposed. */
    const val MAX_GLARE_SHARE = 0.25

    const val DARK_PERCENTILE = 0.05
    const val BRIGHT_PERCENTILE = 0.95

    /** A tile with less contrast says nothing about sharpness. */
    const val MIN_CONTRAST = 64
    const val STEP_PERCENTILE = 0.98
    const val MIN_EDGE_TILES = 12
    const val SHARP_FROM = 0.18

    /** Degrees from level. A page that is held more steeply probably hangs or stands. */
    const val MIN_TILT = 12.0
    const val MAX_TILT = 50.0
}
