package de.majuwa.android.pdfscan.rebuild

/** Raised when the same page gives another plan. */
const val REBUILD_VERSION = 2

/**
 * The limits of retyping. All are untuned. They lean towards keeping the picture: a word or a tile
 * that is in doubt stays as photographed. Changing one raises [REBUILD_VERSION].
 */
object RebuildThresholds {
    /** A word needs at least this confidence of the recognition. */
    const val MIN_CONFIDENCE = 0.8f

    /** Ink: darker than this, or more coloured than [INK_CHROMA]. Values are 0..255. */
    const val INK_LUMA = 204
    const val INK_CHROMA = 38

    /** How far a box may grow to reach clean paper, as a part of the height of the word. */
    const val MAX_GROWTH = 0.25

    /** The median of a side of a cleaned box must be paper: at least this light and this grey. */
    const val PAPER_SIDE_LUMA = 230
    const val PAPER_SIDE_CHROMA = 15

    /**
     * The median of all pixels of a cleaned box that are no ink must be paper as light and grey as a
     * blank tile, so that no word of a tinted box is painted white. A side alone does not tell that:
     * it can be the soft edge of a stem.
     */
    const val PAPER_LUMA = 239
    const val PAPER_CHROMA = 13

    /** A pixel below this away from any ink is faint print; so many of the box may be. */
    const val FAINT_LUMA = 232
    const val MAX_FAINT_SHARE = 0.003

    /** A mark this small, as a part of the ink height of its word, is a dot, comma, accent or dash. */
    const val SMALL_MARK = 0.38

    /**
     * A mark whose bottom is this far above the line, as a part of the text size, with nothing under
     * it, is raised: a hyphen, quote or footnote sign. One whose top is at most [LOW_EM] above the
     * line with nothing over it is low: a full stop or comma. A letter with a part [DESCENDER_EM]
     * below the line hangs below it.
     */
    const val RAISED_EM = 0.15
    const val LOW_EM = 0.3
    const val DESCENDER_EM = 0.1

    /** A row with an unbroken run of ink this long, as a part of the ink height, is a rule or a strike. */
    const val MAX_RUN = 2.0

    /** A word may cover at most this part of the box of another word. */
    const val MAX_NEIGHBOUR_OVERLAP = 0.25

    /** The ink width of a word against that of the font at the size of its line. */
    const val MIN_STRETCH = 0.75
    const val MAX_STRETCH = 1.35

    /** The same for the height, and for the width of words of one or two characters. */
    const val MIN_SHAPE = 0.6
    const val MAX_SHAPE = 1.6

    /** A line takes the size of its block when it differs by at most this part. */
    const val BLOCK_SIZE_TOLERANCE = 0.1
    const val MAX_SLOPE = 0.03
    const val MAX_BASELINE_ERROR = 0.15
    const val MIN_POINTS = 5.0
    const val MAX_POINTS = 60.0

    /** The colour of a word comes from this darkest part of its ink. */
    const val COLOUR_SHARE = 0.3
    const val BLACK_LUMA = 115
    const val BLACK_CHROMA = 31

    /** The side of a tile in millimetres. */
    const val TILE_MM = 2.0

    /**
     * A tile is blank paper only without any pixel below [BLANK_MIN_LUMA] or above [BLANK_MAX_CHROMA],
     * with at most [MAX_FAINT_TILE_SHARE] pixels below [BLANK_FAINT_LUMA] or above [BLANK_FAINT_CHROMA],
     * and with a mean at least this light and grey.
     */
    const val BLANK_MIN_LUMA = 217
    const val BLANK_MAX_CHROMA = 31
    const val BLANK_FAINT_LUMA = 232
    const val BLANK_FAINT_CHROMA = 20
    const val MAX_FAINT_TILE_SHARE = 0.005
    const val BLANK_MEAN_LUMA = 239.0
    const val BLANK_MEAN_CHROMA = 13.0

    /** A group of kept tiles this large with this share of ink is a picture, kept as a whole rectangle. */
    const val PICTURE_CM2 = 4.0
    const val PICTURE_INK_SHARE = 0.3

    /** With more of the page than this in pictures, it stays the page image. */
    const val MAX_PICTURE_SHARE = 0.6
}
