package de.majuwa.android.pdfscan.imaging

/** Grid cells per side that are sampled to find the extent of a curved page. */
private const val COVER_CELLS = 128

private val WHOLE_PAGE = PageRect(0.0, 0.0, 1.0, 1.0)

/**
 * The part of a photo that one page shows. With [straight] edges its corners bound it. [window] is
 * the part of the page that is needed; [map] still covers the whole page.
 */
class PageArea(
    val map: PageMap,
    val straight: Boolean,
    val window: PageRect = WHOLE_PAGE,
) {
    /** Points of the upright photo whose bounding box holds the whole area of [window]. */
    fun covering(): List<Point> {
        val cells = if (straight) 1 else COVER_CELLS
        val out = DoubleArray(2)
        return (0..cells).flatMap { row ->
            (0..cells).map { column ->
                map.map(
                    window.left + (window.right - window.left) * column / cells,
                    window.top + (window.bottom - window.top) * row / cells,
                    out,
                )
                Point(out[0], out[1])
            }
        }
    }
}

fun Quad.area(): PageArea = PageArea(pageMap(), straight = !curved)
