package de.majuwa.android.pdfscan.imaging

/** A rectangle in fractions (0..1) of the output page. */
data class PageRect(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
)

/**
 * Which tiles of a page lie under glare, row by row. The grid is that of an analysis image of
 * [width] x [height] pixels; being in page fractions it applies to any output size.
 */
class GlareMask internal constructor(
    internal val width: Int,
    internal val height: Int,
    internal val columns: Int,
    internal val rows: Int,
    internal val tiles: BooleanArray,
) {
    /** The bounding box of every connected group of tiles. */
    fun areas(): List<PageRect> =
        groups(tiles, columns, rows).map { group ->
            PageRect(
                left = xEdge(group.minOf { it % columns }),
                top = yEdge(group.minOf { it / columns }),
                right = xEdge(group.maxOf { it % columns } + 1),
                bottom = yEdge(group.maxOf { it / columns } + 1),
            )
        }

    /** The left edge of the tile [column]; the last tile takes the remaining pixels. */
    internal fun xEdge(column: Int): Double = edge(column, columns, width)

    internal fun yEdge(row: Int): Double = edge(row, rows, height)

    private fun edge(
        index: Int,
        count: Int,
        length: Int,
    ): Double = if (index == count) 1.0 else index * PaperThresholds.TILE_SIZE / length.toDouble()
}
