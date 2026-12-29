package de.majuwa.android.pdfscan.rebuild

import java.text.Normalizer
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val DIAERESIS = '\u0308'
private const val MARKS_OF_UMLAUT = 2

/** Characters printed as this many separate marks; all others are one. */
private val PARTS =
    mapOf(
        'i' to 2,
        'j' to 2,
        '!' to 2,
        '?' to 2,
        ':' to 2,
        ';' to 2,
        '=' to 2,
        '"' to 2,
        '\u201C' to 2,
        '\u201D' to 2,
        '\u201E' to 2,
        '\u00AB' to 2,
        '\u00BB' to 2,
        '%' to 3,
    )

/** Characters with marks of their own that are small against a word, and how many. */
private val SMALL =
    mapOf(
        '.' to 1,
        ',' to 1,
        '\'' to 1,
        '\u2019' to 1,
        '\u2018' to 1,
        '\u201A' to 1,
        '`' to 1,
        '\u00B4' to 1,
        '-' to 1,
        '\u2013' to 1,
        '\u2014' to 1,
        '\u2010' to 1,
        '*' to 1,
        '\u00B0' to 1,
        '^' to 1,
        '~' to 1,
        '\u00B7' to 1,
        '\u2022' to 1,
        'i' to 1,
        'j' to 1,
        '!' to 1,
        '?' to 1,
        ':' to 2,
        ';' to 2,
        '=' to 2,
        '"' to 2,
        '\u201C' to 2,
        '\u201D' to 2,
        '\u201E' to 2,
        '\u00AB' to 2,
        '\u00BB' to 2,
        '%' to 2,
    )

private fun accents(char: Char): String = Normalizer.normalize(char.toString(), Normalizer.Form.NFD).drop(1)

private fun parts(char: Char): Int {
    val accents = accents(char)
    if (accents.isEmpty()) return PARTS[char] ?: 1
    return 1 + accents.sumOf { if (it == DIAERESIS) MARKS_OF_UMLAUT else 1 }
}

private fun smallParts(char: Char): Int {
    val accents = accents(char)
    if (accents.isEmpty()) return SMALL[char] ?: 0
    return accents.sumOf { if (it == DIAERESIS) MARKS_OF_UMLAUT else 1 }
}

/**
 * Whether every mark of the ink can be a part of [text]. It catches what the recognition left out
 * and what would be painted away with the word: a full stop, a hyphen, a footnote sign, an underline,
 * a stroke through the word or the dots of an umlaut that was read without them. Letters that touch
 * make fewer marks, which is fine.
 */
internal fun explains(
    text: String,
    ink: WordInk,
): Boolean {
    val height = ink.bounds.height
    val small = ink.marks.count { it.height < Limits.SMALL_MARK * height }
    val umlauts = text.count { DIAERESIS in accents(it) }
    return ink.marks.size <= text.sumOf { parts(it) } &&
        small <= text.sumOf { smallParts(it) } &&
        small >= umlauts &&
        ink.longestRun <= Limits.MAX_RUN * height
}
