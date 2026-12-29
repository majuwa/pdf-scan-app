package de.majuwa.android.pdfscan.imaging

/** Grid cells per side that are sampled to find the extent of a curved page. */
private const val COVER_CELLS = 128

/** The part of a photo that one page shows. With [straight] edges its corners bound it. */
class PageArea(
    val map: PageMap,
    val straight: Boolean,
) {
    /** Points of the upright photo whose bounding box holds the whole area. */
    fun covering(): List<Point> {
        val cells = if (straight) 1 else COVER_CELLS
        val out = DoubleArray(2)
        return (0..cells).flatMap { row ->
            (0..cells).map { column ->
                map.map(column.toDouble() / cells, row.toDouble() / cells, out)
                Point(out[0], out[1])
            }
        }
    }
}

fun Quad.area(): PageArea = PageArea(pageMap(), straight = !curved)
