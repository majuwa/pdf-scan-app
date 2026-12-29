package de.majuwa.android.pdfscan.imaging

/** Share of the page left out at each side. */
private const val EDGE_TRIM = 0.004

/**
 * The part of the page that is rendered. A corner set by hand is rarely exact, and one just outside
 * the page would show a sliver of the surface around it.
 */
fun PageArea.trimmed(): PageArea {
    val whole = map
    val rest = 1 - 2 * EDGE_TRIM
    return PageArea({ u, v, out -> whole.map(EDGE_TRIM + u * rest, EDGE_TRIM + v * rest, out) }, straight, window)
}
