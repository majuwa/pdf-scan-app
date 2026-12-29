package de.majuwa.android.pdfscan.imaging

/**
 * Every threshold of the glare detection and the sheen reduction, on sRGB-encoded values from 0 to 1.
 * They are untuned: no real photo with glare was measured. Changing one raises [RENDERER_VERSION].
 */
internal object GlareThresholds {
    /** The paper reference needs flat tiles of at least this share. */
    const val MIN_REFERENCE_SHARE = 0.1

    /** A tile this much brighter than the paper, with little contrast, is washed out. */
    const val BRIGHTER_THAN_PAPER = 0.07

    /** Largest distance between the 95th and 5th luma percentile of a washed out tile. */
    const val MAX_CONTRAST = 0.45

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

    /** The clean dark floor is this percentile of the floors of the tiles around an area. */
    const val CLEAN_FLOOR_PERCENTILE = 0.25

    /** Never more than this is subtracted. */
    const val MAX_SHEEN = 0.25

    /** A pixel with a channel from this value on is clipped and stays as it is. */
    const val CLIPPED_CHANNEL = 250
}
