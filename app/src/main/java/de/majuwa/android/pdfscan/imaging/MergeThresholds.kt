package de.majuwa.android.pdfscan.imaging

/**
 * Version of the alignment and merge of several shots. Raise it when a change here alters the
 * pixels of a merged page; pages with one shot do not depend on it.
 */
const val MERGE_VERSION = 2

/** The limits of the alignment and merge of several shots. All of them are untuned. */
internal object MergeThresholds {
    /** A block has texture when its standard deviation is at least this share of the range. */
    const val MIN_TEXTURE = 0.04

    /** A match needs this correlation and this lead over the best place further away. */
    const val MIN_CORRELATION = 0.7
    const val MIN_LEAD = 0.05
    const val LEAD_DISTANCE = 2

    const val RANSAC_ROUNDS = 200
    const val RANSAC_SEED = 1

    /** A shot shows the same page with this many inliers and this share of the matched blocks. */
    const val COARSE_INLIERS = 12
    const val COARSE_SHARE = 0.4
    const val MIDDLE_INLIERS = 20
    const val MIDDLE_SHARE = 0.5

    /** A block offset counts when it is this close to the median of its neighbours, in pixels. */
    const val NEIGHBOUR_DISTANCE = 1.5

    /** Nodes of the offset grid across and down the page. */
    const val GRID_COLUMNS = 9
    const val GRID_ROWS = 12

    /** Weight of "no offset" at a node, which decides where there are no blocks. */
    const val GRID_PRIOR = 0.5

    /** The offsets are at most this share of the long edge of the page. */
    const val MAX_OFFSET = 0.01

    /** A verified block correlates this well at its expected place, with the best place this near. */
    const val VERIFIED_CORRELATION = 0.8
    const val VERIFIED_DISTANCE = 1

    /** A shot is exact with this many verified blocks and these shares, overall and per quarter. */
    const val EXACT_BLOCKS = 24
    const val EXACT_SHARE = 0.7
    const val QUARTER_SHARE = 0.5
    const val QUARTER_BLOCKS = 4

    /** Around replaced tiles: blocks this many tiles away must be verified, and few must not be. */
    const val NEARBY_TILES = 5
    const val NEARBY_VERIFIED = 3
    const val NEARBY_UNVERIFIED_SHARE = 0.25

    /**
     * Where two shots mix, their print is compared in windows of this size on the analysis picture.
     * It may be shifted by at most [SEAM_SHIFT] pixels, and only this share of the windows may fail.
     */
    const val SEAM_WINDOW = 28
    const val SEAM_SEARCH = 4
    const val SEAM_SHIFT = 1.0
    const val SEAM_CORRELATION = 0.7
    const val SEAM_FAILED_SHARE = 0.1

    /** The light of a shot is measured on tiles this many steps outside an area. */
    const val LIGHT_RING_FROM = 2
    const val LIGHT_RING_TO = 4
    const val LIGHT_TILES = 6
    const val LIGHT_PERCENTILE = 0.9
    const val MIN_GAIN = 0.4
    const val MAX_GAIN = 2.5
    const val MAX_GAIN_SPREAD = 1.25

    /** The other shot must be at least this much darker under the glare, as luma from 0 to 1. */
    const val MIN_BENEFIT = 0.02

    /** Where a corner weight starts and ends to count, so that two shots mix over a short way. */
    const val SEAM_FROM = 0.35
    const val SEAM_TO = 0.65

    /** Another shot is used alone with at most this share of the glare of the first one, */
    const val ALONE_GLARE_RATIO = 0.5

    /** and only when the first one has glare on at least this share of its tiles. */
    const val ALONE_MIN_GLARE = 0.005
}
