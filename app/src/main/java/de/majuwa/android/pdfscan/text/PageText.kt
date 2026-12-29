package de.majuwa.android.pdfscan.text

/** A rectangle in fractions (0..1) of the output page, from its top left corner. */
data class Box(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
)

/** A recognised word with the confidence (0..1) of the recognition. */
data class Word(
    val text: String,
    val box: Box,
    val confidence: Float,
)

/** The words of one line in reading order. */
data class TextLine(
    val words: List<Word>,
)

/** The recognised text of a page; the lines keep the order of their blocks. */
data class PageText(
    val lines: List<TextLine> = emptyList(),
)
