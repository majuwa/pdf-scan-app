package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.pdf.TextMetrics
import de.majuwa.android.pdfscan.pdf.TrueTypeFont
import java.text.Normalizer
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val DIAERESIS = '\u0308'
private const val MARKS_OF_UMLAUT = 2
private const val THOUSAND = 1000.0
private const val BASELINE_MARKS = 3

/** Signs with a lower mark of their own although they reach up: the lower dot of a colon. */
private val LOWER_DOT = setOf(':', ';', '%')

/** Signs with a mark of their own that does not reach the line, beyond those that are wholly raised. */
private val RAISED_PART = setOf('%')

/** Signs printed as two marks side by side. */
private val PAIRS = setOf('"', '\u201C', '\u201D', '\u201E', '\u00AB', '\u00BB')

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

/** How many marks of [char] stand alone above the line, and how many alone below the middle of x. */
private class Places(
    val raised: Int,
    val low: Int,
)

/** Where the marks of [char] stand, from the bounds of its glyph in [font]. */
private fun places(
    char: Char,
    font: TrueTypeFont,
): Places {
    if (accents(char).isNotEmpty()) return Places(0, 0)
    val bounds = font.bounds(font.glyph(char))
    val scale = THOUSAND / font.unitsPerEm
    val count = if (char in PAIRS) 2 else 1
    val raised = bounds.yMin * scale > Limits.RAISED_EM * THOUSAND || char in RAISED_PART
    val low = bounds.yMax * scale < Limits.LOW_EM * THOUSAND || char in LOWER_DOT
    return Places(if (raised) count else 0, if (low) count else 0)
}

/** Whether another mark lies under, or with [above] over, at least half of [mark]. */
private fun covered(
    mark: Rect,
    marks: List<Rect>,
    above: Boolean,
): Boolean =
    marks.any { other ->
        val beyond = if (above) other.bottom <= mark.top + 1 else other.top >= mark.bottom - 1
        other != mark && beyond && (minOf(mark.right, other.right) - maxOf(mark.left, other.left)) * 2 >= mark.width
    }

/**
 * The line that the letters stand on: a straight line through the bottoms of the larger marks. The
 * [descenders] lowest of them are letters that hang below it.
 */
private fun baselineOf(
    ink: WordInk,
    descenders: Int,
    descent: Double,
): (Rect) -> Double {
    val body = ink.marks.filter { it.height >= Limits.SMALL_MARK * ink.bounds.height }.ifEmpty { ink.marks }
    val centre = { mark: Rect -> (mark.left + mark.right) / 2.0 }
    val slopes =
        if (body.size < BASELINE_MARKS) {
            emptyList()
        } else {
            body.indices.flatMap { first ->
                (first + 1 until body.size).mapNotNull { second ->
                    val run = centre(body[second]) - centre(body[first])
                    if (run == 0.0) null else (body[second].bottom - body[first].bottom) / run
                }
            }
        }
    val slope = if (slopes.isEmpty()) 0.0 else median(slopes).coerceIn(-Limits.MAX_SLOPE, Limits.MAX_SLOPE)
    // Lowest first.
    val rest =
        body
            .map { it.bottom - slope * centre(it) }
            .sortedDescending()
            .drop(descenders)
            .sorted()
    val start =
        if (rest.isEmpty()) {
            body.maxOf { it.bottom - slope * centre(it) } - descent
        } else {
            rest[rest.size / 2]
        }
    return { start + slope * centre(it) }
}

/**
 * Whether no more marks stand alone above the line or low on it than [text] has there. Only the
 * place tells a lost footnote sign, full stop, comma, quote or hyphen from letters that touch and
 * make up for it in the count of marks.
 */
private fun placed(
    text: String,
    ink: WordInk,
    metrics: TextMetrics,
    font: TrueTypeFont,
): Boolean {
    val places = text.map { places(it, font) }
    val size = ink.bounds.height / ((metrics.yMax - metrics.yMin) / THOUSAND)
    val scale = THOUSAND / font.unitsPerEm
    val descenders = text.count { font.bounds(font.glyph(it)).yMin * scale < -Limits.DESCENDER_EM * THOUSAND }
    val baseline = baselineOf(ink, descenders, -metrics.yMin / THOUSAND * size)
    val raised =
        ink.marks.count {
            it.bottom <= baseline(it) - Limits.RAISED_EM * size && !covered(it, ink.marks, above = false)
        }
    val low =
        ink.marks.count {
            it.top >= baseline(it) - Limits.LOW_EM * size && !covered(it, ink.marks, above = true)
        }
    return raised <= places.sumOf { it.raised } && low <= places.sumOf { it.low }
}

/**
 * Whether every mark of the ink can be a part of [text]. It catches what the recognition left out
 * and what would be painted away with the word: a full stop, a hyphen, a footnote sign, an underline,
 * a stroke through the word or the dots of an umlaut that was read without them. Letters that touch
 * make fewer marks, so marks are also told apart by their place. A lost sign that touches a letter,
 * or is as tall as one and stands on the line, can only be caught by the width or the count.
 */
internal fun explains(
    text: String,
    ink: WordInk,
    metrics: TextMetrics,
    font: TrueTypeFont,
): Boolean {
    val height = ink.bounds.height
    val small = ink.marks.count { it.height < Limits.SMALL_MARK * height }
    val umlauts = text.count { DIAERESIS in accents(it) }
    return ink.marks.size <= text.sumOf { parts(it) } &&
        small <= text.sumOf { smallParts(it) } &&
        small >= umlauts &&
        ink.longestRun <= Limits.MAX_RUN * height &&
        placed(text, ink, metrics, font)
}
