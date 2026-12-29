package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.pdf.TextMetrics
import de.majuwa.android.pdfscan.text.Word
import kotlin.math.abs
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val THOUSAND = 1000.0
private const val LONG_WORD = 3
private const val FIT_WORDS = 3

/** A word that may be retyped: its ink and the measures of the font. */
internal class Candidate(
    val word: Word,
    val ink: WordInk,
    val metrics: TextMetrics,
) {
    private val long get() = word.text.length >= LONG_WORD

    /** The text size in pixels at which the font is as wide as the ink, or as high for a short word. */
    val size: Double
        get() =
            if (long) {
                ink.bounds.width / (metrics.inkWidth / THOUSAND)
            } else {
                ink.bounds.height / ((metrics.yMax - metrics.yMin) / THOUSAND)
            }

    val centre: Double get() = (ink.bounds.left + ink.bounds.right) / 2.0

    /** How the word is set at [size], or null when its shape does not fit the font: a letter is lost. */
    fun fit(size: Double): Fit? {
        val wide = ink.bounds.width / (metrics.inkWidth / THOUSAND * size)
        val high = ink.bounds.height / ((metrics.yMax - metrics.yMin) / THOUSAND * size)
        val widths = if (long) Limits.MIN_STRETCH..Limits.MAX_STRETCH else Limits.MIN_SHAPE..Limits.MAX_SHAPE
        if (wide !in widths || high !in Limits.MIN_SHAPE..Limits.MAX_SHAPE) return null
        val stretch = if (long) wide else 1.0
        // A short word keeps the shape of the font and stands in the middle of its ink.
        val inkLeft = centre - metrics.inkWidth / THOUSAND * size * stretch / 2
        return Fit(
            this,
            stretch,
            penLeft = inkLeft - metrics.leftBearing / THOUSAND * size * stretch,
            advance = metrics.advance / THOUSAND * size * stretch,
            baseline = ink.bounds.bottom + metrics.yMin / THOUSAND * size,
        )
    }
}

/** Where and how wide a candidate is set, in pixels. [baseline] is what its own ink says. */
internal class Fit(
    val candidate: Candidate,
    val stretch: Double,
    val penLeft: Double,
    val advance: Double,
    val baseline: Double,
)

/** A straight baseline: y = [start] + [slope] x. */
internal class Baseline(
    val start: Double,
    val slope: Double,
) {
    fun at(x: Double): Double = start + slope * x
}

/**
 * The Theil-Sen line through the baselines of the words, which one wrong word does not tilt; with
 * few words a level one. Null when it slopes too much to be a line of this page.
 */
internal fun baseline(fits: List<Fit>): Baseline? {
    if (fits.size < FIT_WORDS) return Baseline(median(fits.map { it.baseline }), 0.0)
    val slopes =
        fits.indices.flatMap { first ->
            (first + 1 until fits.size).mapNotNull { second ->
                val run = fits[second].candidate.centre - fits[first].candidate.centre
                if (run == 0.0) null else (fits[second].baseline - fits[first].baseline) / run
            }
        }
    if (slopes.isEmpty()) return null
    val slope = median(slopes)
    if (abs(slope) > Limits.MAX_SLOPE) return null
    return Baseline(median(fits.map { it.baseline - slope * it.candidate.centre }), slope)
}

/** The words of one line that are retyped, with their common size in pixels and baseline. */
internal class LineFit(
    val size: Double,
    val baseline: Baseline,
    val fits: List<Fit>,
)

/**
 * Sets the candidates of one line at [size]; those that do not fit its baseline are left out. Null
 * when no word can be set.
 */
internal fun setLine(
    candidates: List<Candidate>,
    size: Double,
): LineFit? {
    val fits = candidates.mapNotNull { it.fit(size) }
    if (fits.isEmpty()) return null
    val line = baseline(fits) ?: return null
    val near = fits.filter { abs(it.baseline - line.at(it.candidate.centre)) <= Limits.MAX_BASELINE_ERROR * size }
    return if (near.isEmpty()) null else LineFit(size, line, near)
}

/**
 * The size of each line: the median of its words, or that of its [block] when the two are close, so
 * that the lines of a paragraph do not differ. Lines without candidates have none.
 */
internal fun lineSizes(
    lines: List<List<Candidate>>,
    blocks: List<Int>,
): List<Double?> {
    val own =
        lines.map { line ->
            val long = line.filter { it.word.text.length >= LONG_WORD }
            (long.ifEmpty { line }).takeIf { it.isNotEmpty() }?.let { words -> median(words.map { it.size }) }
        }
    val shared =
        own.indices
            .filter { own[it] != null }
            .groupBy { blocks[it] }
            .mapValues { (_, members) -> median(members.mapNotNull { own[it] }) }
    return own.mapIndexed { index, size ->
        val block = shared[blocks[index]]
        if (size != null && block != null && abs(size - block) <= Limits.BLOCK_SIZE_TOLERANCE * block) block else size
    }
}
