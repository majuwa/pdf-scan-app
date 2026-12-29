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
)

/** The recognised text with what the models read put in. */
fun ModelPage.corrected(): Corrected {
    val results = regions.map { it to if (it.skipped) null else decide(base, glare, it) }
    val replaced = mutableMapOf<Int, List<ReadWord>>()
    val added = mutableListOf<List<ReadWord>>()
    results.forEach { (reading, result) ->
        if (result == null) return@forEach
        val byLine = result.words.groupBy { it.line }
        if (reading.region.lines.isEmpty()) {
            added += byLine.entries.sortedBy { it.key }.map { it.value }
        } else {
            reading.region.lines.forEach { replaced[it] = byLine[it].orEmpty() }
        }
    }
    val newBlock = (base.lines.maxOfOrNull { it.block } ?: -1) + 1
    val lines =
        base.lines.mapIndexed { index, line ->
            val words =
                replaced[index]
                    ?: line.words.map { ReadWord(it, index, it.isUncertain(glare)) }
            line.block to words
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
    )
}

/** The next reading that the area needs, or null when nothing is left to ask. */
internal fun ModelPage.nextStep(
    reading: RegionReading,
    strict: Boolean,
    unavailable: Set<Step>,
): Step? {
    if (reading.skipped) return null
    val words = ocrWords(base, reading.region).size
    val firstReadings = listOf(Step.FIRST, Step.SECOND)
    for (step in firstReadings) {
        val answer = reading.answer(step) ?: return step.takeIf { it !in unavailable }
        if (!usable(answer, words)) return null
    }
    if (decide(base, glare, reading)?.open != true) return null
    // Opus has no endpoint without data retention.
    val stronger = listOfNotNull(Step.SONNET, Step.OPUS.takeUnless { strict })
    return stronger.firstOrNull { reading.answer(it) == null && it !in unavailable }
}
