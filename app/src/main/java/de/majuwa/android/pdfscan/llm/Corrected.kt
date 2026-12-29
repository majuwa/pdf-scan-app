package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.UncertainLine
import de.majuwa.android.pdfscan.text.isUncertain

/** The text of a page after the models read its areas, and what a person should still check. */
data class Corrected(
    val text: PageText,
    val uncertain: List<UncertainLine>,
    /** Areas that no model read; their text is that of the recognition. */
    val notRead: List<Box>,
    val unplaced: List<String>,
    val illegible: List<Box>,
    /** For each word of [text], line by line, whether the report lists it. */
    val listed: List<List<Boolean>> = emptyList(),
)

/** The recognised text with what the models read put in. */
fun ModelPage.corrected(): Corrected {
    val results = regions.map { it to if (it.skipped) null else decide(base, glare, it) }
    val replaced = mutableMapOf<Int, List<List<ReadWord>>>()
    val added = mutableListOf<List<ReadWord>>()
    results.forEach { (reading, result) ->
        if (result == null) return@forEach
        val byLine =
            result.words
                .groupBy { it.line }
                .entries
                .sortedBy { it.key }
                .map { it.value }
        val lines = reading.region.lines
        if (lines.isEmpty()) {
            added += byLine
        } else {
            // The lines of an area follow each other, so all of its text goes where the first was.
            lines.forEach { replaced[it] = emptyList() }
            replaced[lines.first()] = byLine
        }
    }
    val newBlock = (base.lines.maxOfOrNull { it.block } ?: -1) + 1
    val lines =
        base.lines.flatMapIndexed { index, line ->
            val words =
                replaced[index]
                    ?: listOf(line.words.map { ReadWord(it, index.toDouble(), it.isUncertain(glare)) })
            words.map { line.block to it }
        } + added.map { newBlock to it }
    val filled = lines.filter { it.second.isNotEmpty() }
    return Corrected(
        text = PageText(filled.map { (block, words) -> TextLine(words.map { it.word }, block) }),
        uncertain =
            filled.mapNotNull { (_, words) ->
                val listed = words.filter { it.listed }.map { it.word.text }
                listed
                    .takeIf { it.isNotEmpty() }
                    ?.let { UncertainLine(words.joinToString(" ") { it.word.text }, it) }
            },
        notRead = results.filter { it.second == null }.map { it.first.region.box },
        unplaced = results.flatMap { it.second?.unplaced.orEmpty() },
        illegible = results.flatMap { it.second?.illegible.orEmpty() },
        listed = filled.map { (_, words) -> words.map { it.listed } },
    )
}

/** The next reading that the area needs, or null when nothing is left to ask. */
internal fun ModelPage.nextStep(
    reading: RegionReading,
    strict: Boolean,
    unavailable: Set<Step>,
): Step? {
    if (reading.skipped) return null
    val words = ocrWords(base, reading.region)

    // A truncated answer is asked for once more, with a higher limit.
    fun due(step: Step): Boolean {
        val answers = reading.answers(step)
        val truncatedOnce = answers.size == 1 && answers.single().finishReason == TRUNCATED
        return step !in unavailable && (answers.isEmpty() || truncatedOnce)
    }
    for (step in listOf(Step.FIRST, Step.SECOND)) {
        val answer = reading.answer(step)
        if (answer == null || !usable(answer, words)) return step.takeIf(::due)
    }
    if (decide(base, glare, reading)?.open != true) return null
    // Opus has no endpoint without data retention.
    return listOfNotNull(Step.SONNET, Step.OPUS.takeUnless { strict }).firstOrNull(::due)
}
