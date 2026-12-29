package de.majuwa.android.pdfscan.imaging

/**
 * Every threshold of the glare detection and the sheen reduction, on sRGB-encoded values from 0 to 1.
 * They are untuned: no real photo with glare was measured. Changing one raises [RENDERER_VERSION].
 */
internal object GlareThresholds {
    /** The paper and the ink reference each need at least this share of the tiles. */
    const val MIN_REFERENCE_SHARE = 0.1

    /** Paper has red/green and blue/green at most this far from one; a sky or a print colour has not. */
    const val MAX_PAPER_TINT = 0.3

    /** Neighbouring flat tiles belong to one surface when their luma differs at most this much. */
    const val SURFACE_LUMA_STEP = 0.04

    /** The same for red/green and blue/green. */
    const val SURFACE_TINT_STEP = 0.06

    /** A tile this much brighter than the paper, with little contrast, is washed out. */
    const val BRIGHTER_THAN_PAPER = 0.07

    /** Largest distance between the 95th and 5th luma percentile of a washed out tile. */
    const val MAX_CONTRAST = 0.45

    /** A tile with at least this contrast holds ink. */
    const val INK_CONTRAST = 0.25

    /** An ink tile is under glare when its dark floor and its brightness are this much raised. */
    const val RAISED_FLOOR = 0.07
    const val RAISED_BRIGHT = 0.05

    /** A pixel from this luma on is near clipping. */
    const val NEAR_CLIPPING = 0.98

    /** Share of near clipped pixels from which a tile counts. */
    const val MIN_CLIPPED_SHARE = 0.6

    /** Paper brighter than this cannot be told from a clipped area. */
    const val MAX_PAPER_FOR_CLIPPING = 0.94

    /** Without paper, at most this share of the surroundings of a clipped area is clipped too. */
    const val MAX_CLIPPED_AROUND = 0.2

    /** Tiles around an area that count as its surroundings without paper. */
    const val AROUND_RADIUS = 2

    /** Smaller groups of tiles are dropped. */
    const val MIN_AREA_TILES = 4

    /** Tiles around an area from which its clean dark floor and brightness are taken. */
    const val CLEAN_RADIUS = 3

    const val FLOOR_PERCENTILE = 0.05
    const val BRIGHT_PERCENTILE = 0.9

    /** Sheen is lowered only where at least this many ink tiles have a floor raised by [EVIDENCE_LIFT]. */
    const val EVIDENCE_TILES = 2
    const val EVIDENCE_LIFT = 0.04

    /**
     * The border of glare is soft. A crossing of the border is sharp when this share of the change
     * in brightness along it happens within [STEP_PIXELS]; with more than [MAX_SHARP_SHARE] sharp
     * crossings the area is taken for print.
     */
    const val SHARP_STEP_SHARE = 0.6
    const val STEP_PIXELS = 6
    const val MAX_SHARP_SHARE = 0.3

    /** A smaller change across the border tells nothing about its softness. */
    const val MIN_BORDER_CHANGE = 0.03

    /** Half the width of the window whose brightest pixel stands for the paper, so that ink does not. */
    const val INK_WINDOW = 3

    /** Never more than this is subtracted. */
    const val MAX_SHEEN = 0.25

    /** A pixel with a channel from this value on is clipped and stays as it is. */
    const val CLIPPED_CHANNEL = 250

    /** Below [CLIPPED_CHANNEL] the subtraction fades in, so that no ring stays around a clipped core. */
    const val FADE_FROM_CHANNEL = 215
}
