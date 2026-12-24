package de.majuwa.android.pdfscan.imaging

/**
 * Every threshold of the paper white correction, on sRGB-encoded values from 0 to 1.
 * They come from a few pages and are starting values.
 */
internal object PaperThresholds {
    const val TILE_SIZE = 14
    const val TILE_PERCENTILE = 0.75

    /** A paper tile is at least this bright. */
    const val MIN_LUMA = 0.3

    /** A paper tile reaches this share of the bright tiles around it. */
    const val MIN_SHARE_OF_SURROUNDINGS = 0.85
    const val SURROUNDINGS_PERCENTILE = 0.9

    /** Tiles in each direction that count as surroundings. */
    const val SURROUNDINGS_RADIUS = 3

    /** Largest distance between the 90th and 50th luma percentile of a paper tile. */
    const val MAX_BRIGHT_SPREAD = 0.04

    /** Largest difference of red/green and blue/green from the colour of the brightest tiles. */
    const val MAX_RATIO_DIFFERENCE = 0.12
    const val BRIGHTEST_SHARE = 0.25

    /** Below this share of paper tiles the page is left unchanged. */
    const val MIN_PAPER_SHARE = 0.02

    /** Coverage is judged on a grid of this many cells per side. */
    const val COVERAGE_CELLS = 4

    /** Share of paper tiles from which a cell counts. */
    const val MIN_CELL_SHARE = 0.1
    const val CURVED_MIN_CELLS = 8
    const val CURVED_MIN_LINES = 3
    const val PLANE_MIN_CELLS = 4
    const val PLANE_MIN_LINES = 2

    /** A region of candidates smaller than this share of the largest one is not the paper to start from. */
    const val MAIN_REGION_SHARE = 0.1

    /** How much darker than the nearest paper a region may be for each tile between them. */
    const val FALLOFF_PER_TILE = 0.003

    const val FIT_ROUNDS = 15
    const val FIT_SCALE = 0.03

    /** A tile further from the fit than this misses it. */
    const val MAX_RESIDUAL = 0.06

    /** With a larger share of missing tiles the next simpler model is used. */
    const val MAX_MISS_SHARE = 0.4

    const val CLAMP_BELOW = 0.95
    const val CLAMP_ABOVE = 1.05

    /** Only prevents a division by tiny values. */
    const val FIELD_FLOOR = 0.1

    /** Brightness of paper after the correction. */
    const val PAPER_LEVEL = 0.97
}
