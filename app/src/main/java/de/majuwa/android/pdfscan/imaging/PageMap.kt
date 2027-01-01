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

/** This map for the page turned by [turns] steps of 90° clockwise. */
fun PageMap.turned(turns: Int): PageMap {
    val inner = this
    return when (turns.mod(Quad.SIDES)) {
        1 -> PageMap { u, v, out -> inner.map(1 - v, u, out) }
        2 -> PageMap { u, v, out -> inner.map(1 - u, 1 - v, out) }
        3 -> PageMap { u, v, out -> inner.map(v, 1 - u, out) }
        else -> inner
    }
}

/** The map of this outline: the perspective transform, or a Coons patch when an edge is curved. */
fun Quad.pageMap(): PageMap = if (curved) CoonsMap(this) else Homography(this)
