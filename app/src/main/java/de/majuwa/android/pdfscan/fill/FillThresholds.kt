package de.majuwa.android.pdfscan.fill

/**
 * Every threshold of the background fill, on sRGB-encoded values from 0 to 1. They are untuned: no
 * real photo with glare was measured. They are strict on purpose, because a spot that stays is only
 * a blemish, while a filled word would be lost. Changing one raises
 * [de.majuwa.android.pdfscan.text.FILL_VERSION].
 */
internal object FillThresholds {
    /** A glare spot covers at most this share of the page, and its bounding box at most the second. */
    const val MAX_SPOT_SHARE = 0.03
    const val MAX_BOX_SHARE = 0.08

    /**
     * Tiles around the spot: up to [SOLID_TILES] steps away are filled completely, up to
     * [HOLE_TILES] the fill fades out, and up to [RING_TILES] the surroundings are measured.
     */
    const val SOLID_TILES = 1
    const val HOLE_TILES = 2
    const val RING_TILES = 4

    /** The long edge of the page holds this many blocks; a block is about 0.3 mm. */
    const val BLOCKS_ALONG_PAGE = 876
    const val MIN_BLOCK = 2

    /** The surroundings follow a plane of colour: every block, and every single pixel. */
    const val RING_TOLERANCE = 0.035
    const val RING_PIXEL_TOLERANCE = 0.12

    /** The largest difference of neighbouring blocks, and of the slope, in the surroundings. */
    const val MAX_RING_STEP = 0.03

    /**
     * Inside the spot, neighbouring blocks and their slopes may differ this much more than in the
     * surroundings, and never more than [MAX_RING_STEP]. A letter or an edge differs more.
     */
    const val EXTRA_STEP = 0.015

    /** The pixels of one block in the spot spread at most this much more than around it. */
    const val EXTRA_RANGE = 0.04

    /** Glare only adds light: nothing in the spot is darker than its surroundings by more. */
    const val MAX_DARKER = 0.02
    const val MAX_DARKER_PIXEL = 0.06

    /** A part of the spot is washed out: nearly white and well above the surroundings. */
    const val WHITE_LUMA = 0.95
    const val MIN_LIFT = 0.08
    const val MIN_WHITE_SHARE = 0.05

    /** The most grain that is put on the fill. */
    const val MAX_GRAIN = 0.02

    /**
     * No area is filled within this many line heights of a word, or of a block of text, so that a
     * line that is hidden between or next to others is never covered.
     */
    const val WORD_MARGIN = 2.0
    const val BLOCK_MARGIN = 1.5
}
