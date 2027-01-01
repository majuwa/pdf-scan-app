package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.text.SetPage

/** Why a page stays the page image. */
enum class Fallback {
    /** No paper white was found, or the colour correction is off. */
    NO_PAPER,

    /** The text could not be read. */
    NO_TEXT,

    /** No word can be retyped with certainty. */
    NO_WORDS,

    /** Pictures cover most of the page. */
    PICTURES,
}

/** What becomes of a page that is to be retyped. */
sealed interface RebuildResult {
    data class PageImage(
        val reason: Fallback,
    ) : RebuildResult

    /** The text of the page, and which of its picture is painted white. */
    class Retyped internal constructor(
        val set: SetPage,
        private val grid: Grid,
        private val kept: BooleanArray,
        private val words: List<Rect>,
        /** How many words are set as text, and how many the picture shows. */
        val retyped: Int,
        val pictured: Int,
    ) : RebuildResult {
        /**
         * Paints blank paper and the retyped words white in the rows from [firstRow] on;
         * [pixels] starts with the first of them and holds [rows] rows of the page.
         */
        fun paint(
            pixels: IntArray,
            firstRow: Int,
            rows: Int,
        ) {
            val width = grid.width
            for (y in firstRow until firstRow + rows) {
                val offset = (y - firstRow) * width
                for (column in 0 until grid.columns) {
                    if (kept[y / grid.tile * grid.columns + column]) continue
                    val left = column * grid.tile
                    pixels.fill(WHITE, offset + left, offset + minOf(width, left + grid.tile))
                }
                words.forEach {
                    if (y >= it.top && y < it.bottom) pixels.fill(WHITE, offset + it.left, offset + it.right)
                }
            }
        }

        /** Whether the pixel is painted white. */
        internal fun paints(
            x: Int,
            y: Int,
        ): Boolean =
            !kept[y / grid.tile * grid.columns + x / grid.tile] ||
                words.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }

        /** The rectangles of the retyped words as left, top, right, bottom. */
        internal fun wordRectangles(): List<Rect> = words
    }
}
