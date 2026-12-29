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
 * [judged] is false when the paper is too bright for glare to be told from it.
 */
class GlareMask internal constructor(
    internal val width: Int,
    internal val height: Int,
    internal val columns: Int,
    internal val rows: Int,
    internal val tiles: BooleanArray,
    val judged: Boolean = true,
) {
    /** The masked tiles themselves, one rectangle for each unbroken run of a row. */
    fun runs(): List<PageRect> =
        (0 until rows).flatMap { row ->
            val starts = (0 until columns).filter { masked(it, row) && !masked(it - 1, row) }
            val ends = (0 until columns).filter { masked(it, row) && !masked(it + 1, row) }
            starts.zip(ends) { first, last -> PageRect(xEdge(first), yEdge(row), xEdge(last + 1), yEdge(row + 1)) }
        }

    private fun masked(
        column: Int,
        row: Int,
    ): Boolean = column in 0 until columns && tiles[row * columns + column]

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
