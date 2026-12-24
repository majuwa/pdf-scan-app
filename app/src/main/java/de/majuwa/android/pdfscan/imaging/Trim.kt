package de.majuwa.android.pdfscan.imaging

/** Share of the page left out at each side. */
private const val EDGE_TRIM = 0.004

/**
 * The outline of the part of the page that is rendered. A corner set by hand is rarely exact, and
 * one just outside the page would show a sliver of the surface around it.
 */
fun Quad.trimmed(): Quad {
    val map = Homography(this)
    val out = DoubleArray(2)

    fun at(
        u: Double,
        v: Double,
    ): Point {
        map.map(u, v, out)
        return Point(out[0], out[1])
    }
    val far = 1 - EDGE_TRIM
    return Quad(at(EDGE_TRIM, EDGE_TRIM), at(far, EDGE_TRIM), at(far, far), at(EDGE_TRIM, far))
}
