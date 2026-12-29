package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.MIN_CONFIDENCE
import de.majuwa.android.pdfscan.text.Word

/** A recognised word and the index of its line in the text of the page. */
internal data class OcrWord(
    val word: Word,
    val line: Int,
) {
    val confident: Boolean get() = word.confidence >= MIN_CONFIDENCE
}

/** One printed word with all that was read of it. */
internal class Entry(
    val first: Token?,
    val second: Token?,
    val ocr: OcrWord?,
) {
    /** What the stronger models read here, in the order of the steps. */
    val strong = mutableListOf<Token>()

    lateinit var box: Box

    /** The line of the page text, or for an area without words the line of the answer. */
    var line: Int = 0

    /** Whether a stronger model is still needed. */
    var open = false

    /** The text that a stronger model settled. */
    var settled: String? = null

    val tokens: List<Token> get() = listOfNotNull(first, second) + strong

    /** A text to align further readings with. */
    val representative: String? get() = first?.text ?: second?.text ?: ocr?.word?.text

    val answerLine: Int get() = first?.line ?: second?.line ?: 0
}

/** The model words that are kept and those outside the recognised text of the area. */
internal class Trimmed(
    val tokens: List<Token>,
    val dropped: List<Token>,
)

/** Drops what stands before the first and after the last word that the recognition read too. */
internal fun trimEdges(
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Trimmed {
    val pairs = align(tokens.map { it.text }, ocr.map { it.word.text })
    val anchored =
        pairs.indices.filter { index ->
            val pair = pairs[index]
            anchors(pair.first?.let { tokens[it].text }, pair.second?.let { ocr[it].word.text })
        }
    if (anchored.isEmpty()) return Trimmed(tokens, emptyList())
    val outside =
        pairs.indices
            .filter { (it < anchored.first() || it > anchored.last()) && pairs[it].second == null }
            .mapNotNull { pairs[it].first }
            // An illegible word is no chatter: it marks a place that has to be listed.
            .filter { tokens[it].text != null }
            .toSet()
    return Trimmed(tokens.filterIndexed { i, _ -> i !in outside }, tokens.filterIndexed { i, _ -> i in outside })
}

/** Lines up both first readings with each other and with the recognised words. */
internal fun entries(
    first: List<Token>,
    second: List<Token>,
    ocr: List<OcrWord>,
): List<Entry> {
    val readings =
        align(first.map { it.text }, second.map { it.text })
            .map { pair -> pair.first?.let { first[it] } to pair.second?.let { second[it] } }
    val texts = readings.map { it.first?.text ?: it.second?.text }
    return align(texts, ocr.map { it.word.text }).map { pair ->
        val reading = pair.first?.let { readings[it] }
        Entry(reading?.first, reading?.second, pair.second?.let { ocr[it] })
    }
}
