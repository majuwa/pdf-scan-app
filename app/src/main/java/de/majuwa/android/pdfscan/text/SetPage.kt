package de.majuwa.android.pdfscan.text

/** How a retyped word looks. [size] is a fraction of the page height, [stretch] 1 for the font as it is. */
data class Face(
    val size: Double,
    val stretch: Double,
    /** As RGB. */
    val colour: Int,
)

/**
 * A word at its place; a null [face] means invisible, the picture shows it. [left] and [width] are
 * fractions of the page width, [baseline] of its height. For a retyped word [left] is where the pen
 * starts and [width] how far it moves; else they are those of the box of the word.
 */
data class SetWord(
    val word: Word,
    val left: Double,
    val baseline: Double,
    val width: Double,
    val face: Face?,
)

/** A line in reading order; [size] is the text size of its words as a fraction of the page height. */
data class SetLine(
    val words: List<SetWord>,
    val size: Double,
)

/** The text of a retyped page. */
data class SetPage(
    val lines: List<SetLine>,
)
