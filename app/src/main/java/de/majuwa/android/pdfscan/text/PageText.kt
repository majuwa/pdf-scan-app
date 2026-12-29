package de.majuwa.android.pdfscan.text

import kotlinx.serialization.Serializable

/** A rectangle in fractions (0..1) of the output page, from its top left corner. */
@Serializable
data class Box(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {
    /** Whether the two share some area; touching edges do not count. */
    fun overlaps(other: Box): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom
}

/** A recognised word with the confidence (0..1) of the recognition. */
@Serializable
data class Word(
    val text: String,
    val box: Box,
    val confidence: Float,
)

/** The words of one line in reading order. Lines with the same [block] belong to one text block. */
@Serializable
data class TextLine(
    val words: List<Word>,
    val block: Int = 0,
)

/** The recognised text of a page; the lines keep the order of their blocks. */
@Serializable
data class PageText(
    val lines: List<TextLine> = emptyList(),
)
