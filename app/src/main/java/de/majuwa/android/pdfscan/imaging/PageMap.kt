package de.majuwa.android.pdfscan.imaging

/** Maps a point of the output page (0..1) to a point in the upright photo (0..1). */
fun interface PageMap {
    /** Writes x to `out[0]` and y to `out[1]`. */
    fun map(
        u: Double,
        v: Double,
        out: DoubleArray,
    )
}

/** The map of this outline: the perspective transform, or a Coons patch when an edge is curved. */
fun Quad.pageMap(): PageMap = if (curved) CoonsMap(this) else Homography(this)
