package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.Word

/** Fewer words than this part of the recognised ones make an answer useless. */
private const val MIN_ANSWER_PART = 0.5

/** Below this number of recognised words the length says nothing. */
private const val MIN_WORDS_TO_COMPARE = 4

/** A word of the result: what the PDF holds, on which line, and whether the report lists it. */
internal data class ReadWord(
    val word: Word,
    val line: Double,
    val listed: Boolean,
)

/** What the answers for one area amount to. */
internal class RegionResult(
    val words: List<ReadWord>,
    /** Words that a reading gave and that could not be put into the text. */
    val unplaced: List<String>,
    /** Where a word could not be read at all. */
    val illegible: List<Box>,
    /** Whether a stronger model is still needed. */
    val open: Boolean,
)

internal fun ocrWords(
    base: PageText,
    region: Region,
): List<OcrWord> = region.lines.flatMap { line -> base.lines[line].words.map { OcrWord(it, line) } }

/** Whether the answer is complete, about as long as the recognised text, and reads this area. */
internal fun usable(
    answer: Answer,
    ocr: List<OcrWord>,
): Boolean {
    if (answer.finishReason != "stop") return false
    val tokens = withoutRemarks(parseTranscription(answer.content), ocr).first
    val tooShort = ocr.size >= MIN_WORDS_TO_COMPARE && tokens.size < ocr.size * MIN_ANSWER_PART
    return tokens.isNotEmpty() && !tooShort && readsArea(tokens, ocr)
}

/** Applies the decision rule, or returns null unless both first readings are there and usable. */
internal fun decide(
    base: PageText,
    glare: List<Box>,
    reading: RegionReading,
): RegionResult? {
    val ocr = ocrWords(base, reading.region)
    val first = reading.answer(Step.FIRST)?.takeIf { usable(it, ocr) }
    val second = reading.answer(Step.SECOND)?.takeIf { usable(it, ocr) }
    if (first == null || second == null) return null
    val one = trimEdges(parseTranscription(first.content), ocr, reading.region)
    val two = trimEdges(parseTranscription(second.content), ocr, reading.region)
    val entries = entries(one.tokens, two.tokens, ocr)
    place(entries, reading.region)
    val region = reading.region
    val glaredRegion = region.lines.isEmpty() || glare.any { it.overlaps(region.box) }
    val inGlare =
        entries.associateWith { entry ->
            // A word without a recognised one was hidden: where exactly is a guess.
            if (entry.ocr == null) glaredRegion else glare.any { it.overlaps(entry.box) }
        }
    entries.forEach { it.open = needsMore(it, inGlare.getValue(it)) }
    val extra = mutableListOf<Token>()
    listOf(Step.SONNET, Step.OPUS)
        .mapNotNull { reading.answer(it) }
        .filter { usable(it, ocr) }
        .forEach {
            extra +=
                settle(entries, trimEdges(parseTranscription(it.content), ocr, reading.region).tokens, inGlare)
        }
    val dropped = (one.dropped + two.dropped + extra).mapNotNull { it.text }
    return result(entries, inGlare, dropped)
}

/** Whether the first two readings and the recognition leave doubt. */
private fun needsMore(
    entry: Entry,
    inGlare: Boolean,
): Boolean {
    val text = agreed(entry.first, entry.second) ?: return true
    val ocr = entry.ocr
    val changed = ocr == null || normalised(ocr.word.text) != normalised(text)
    val contradicted = ocr != null && ocr.confident && changed
    return contradicted || (inGlare && risky(text, changed))
}

/** The word that both first readings give without a mark, or null. */
private fun agreed(
    first: Token?,
    second: Token?,
): String? {
    val clear = listOfNotNull(first, second).filterNot { it.marked }.mapNotNull { it.text }
    return clear.takeIf { it.size == 2 && it.map(::normalised).distinct().size == 1 }?.first()
}

/**
 * Words that glare makes guesswork: numbers, names and camera models. Every German noun starts with
 * a capital, so that alone counts only when the recognition does not confirm the word.
 */
private fun risky(
    text: String,
    unconfirmed: Boolean,
): Boolean =
    text.any(Char::isDigit) ||
        text.dropWhile { !it.isLetter() }.drop(1).any(Char::isUpperCase) ||
        (unconfirmed && text.firstOrNull(Char::isLetter)?.isUpperCase() == true)

/**
 * A word is settled when a stronger model reads it without a mark, as an earlier reading did without
 * one. Returns the words that fit no place.
 */
private fun settle(
    entries: List<Entry>,
    tokens: List<Token>,
    inGlare: Map<Entry, Boolean>,
): List<Token> {
    val pairs = align(entries.map { it.representative }, tokens.map { it.text })
    pairs.forEach { pair ->
        val entry = pair.first?.let { entries[it] } ?: return@forEach
        val token = pair.second?.let { tokens[it] } ?: return@forEach
        val clear = token.text?.takeUnless { token.marked }
        if (entry.open && clear != null && confirmed(entry, clear, inGlare.getValue(entry))) {
            entry.settled = clear
            entry.open = false
        }
        entry.strong.add(token)
    }
    return pairs.filter { it.first == null }.mapNotNull { pair -> pair.second?.let { tokens[it] } }
}

private fun confirmed(
    entry: Entry,
    text: String,
    inGlare: Boolean,
): Boolean {
    val earlier = entry.tokens.filterNot { it.marked }.mapNotNull { it.text }
    // Under glare the recognition is no witness.
    val ocr =
        entry.ocr
            ?.takeIf { it.confident && !inGlare }
            ?.word
            ?.text
    return (earlier + listOfNotNull(ocr)).any { normalised(it) == normalised(text) }
}

/** The text for an entry that no stronger model settled, or null for none. */
private fun best(entry: Entry): String? {
    val ocr = entry.ocr
    val strong = entry.strong.asReversed()
    val runs = listOfNotNull(entry.first, entry.second)
    if (!entry.open) return entry.first?.text
    val clear = runs.filterNot { it.marked }.mapNotNull { it.text }
    return strong.firstOrNull { !it.marked && it.text != null }?.text
        ?: clear.firstOrNull { it == ocr?.word?.text }
        ?: clear.firstOrNull()
        ?: ocr?.takeIf { it.confident }?.word?.text
        ?: strong.firstNotNullOfOrNull { it.text }
        ?: runs.firstNotNullOfOrNull { it.text }
        ?: ocr?.word?.text
}

private fun result(
    entries: List<Entry>,
    inGlare: Map<Entry, Boolean>,
    dropped: List<String>,
): RegionResult {
    val words = mutableListOf<ReadWord>()
    val unplaced = dropped.toMutableList()
    val illegible = mutableListOf<Box>()
    val texts = entries.map { it.settled ?: best(it) }
    entries.forEachIndexed { index, entry ->
        val text = texts[index]
        val listed = entry.open || inGlare.getValue(entry) || doubted(entry) || changes(entry, text)
        when {
            text == null -> {
                illegible.add(entry.box)
            }

            stray(
                entry,
                entries.getOrNull(index - 1),
                entries.getOrNull(index + 1),
            ) || splitOff(entries, texts, index) -> {
                unplaced.add(text)
            }

            else -> {
                val confidence = entry.ocr?.word?.confidence ?: 1f
                words.add(ReadWord(Word(text, entry.box, confidence), entry.line, listed))
            }
        }
    }
    return RegionResult(words, unplaced.distinct(), illegible, entries.any { it.open })
}

/** Whether [text] is not what the recognition read there, or the recognition read nothing. */
private fun changes(
    entry: Entry,
    text: String?,
): Boolean =
    entry.ocr
        ?.word
        ?.text
        ?.let(::normalised) != text?.let(::normalised)

/** Whether any reading marked the word or the readings differ. */
private fun doubted(entry: Entry): Boolean =
    entry.first == null ||
        entry.second == null ||
        entry.tokens.any { it.marked } ||
        entry.tokens
            .map { normalised(it.text.orEmpty()) }
            .distinct()
            .size > 1 ||
        entry.ocr?.let { it.confident && normalised(it.word.text) != normalised(entry.first.text.orEmpty()) } == true

/**
 * A recognised word that no model read and that is doubtful or already part of its neighbour, as
 * when the recognition splits a word.
 */
private fun stray(
    entry: Entry,
    before: Entry?,
    after: Entry?,
): Boolean {
    val ocr = entry.ocr
    if (ocr == null || entry.tokens.isNotEmpty()) return false
    val part = ocr.word.text.lowercase()
    val contained =
        listOfNotNull(before, after).any {
            it.ocr?.line == ocr.line && it.tokens.any { token -> token.text?.lowercase()?.contains(part) == true }
        }
    return contained || !ocr.confident
}

/**
 * A word that only one reading has, without a recognised one, and that is the start or end which
 * the other reading wrote together with the neighbour: "Vogel zug" beside "Vogelzug".
 */
private fun splitOff(
    entries: List<Entry>,
    texts: List<String?>,
    index: Int,
): Boolean {
    val entry = entries[index]
    val own = listOfNotNull(entry.first, entry.second).singleOrNull()
    val part = own?.text?.lowercase()
    if (entry.ocr != null || part == null) return false
    val fromFirst = entry.first != null

    fun joined(
        neighbour: Int,
        touches: String.(String) -> Boolean,
    ): Boolean {
        val beside = entries.getOrNull(neighbour) ?: return false
        val other = (if (fromFirst) beside.second else beside.first)?.text?.lowercase() ?: return false
        val same = (if (fromFirst) beside.first else beside.second)?.text?.lowercase()
        return other != same && other.touches(part) && texts[neighbour]?.lowercase()?.touches(part) == true
    }
    return joined(index - 1) { endsWith(it) } || joined(index + 1) { startsWith(it) }
}
