package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import kotlinx.serialization.Serializable

/** The readings of one area in the order in which they are made. */
enum class Step { FIRST, SECOND, SONNET, OPUS }

/** One answer of a model, as it was received. */
@Serializable
data class Answer(
    val step: Step,
    val model: String,
    val content: String,
    val finishReason: String?,
    val cost: Double = 0.0,
)

/** The finish reason of a record of cost and partial text that came with an error; it is no answer. */
internal const val FAILED_ANSWER = "error"

/** The finish reason of an answer that reached its limit of words. */
internal const val TRUNCATED = "length"

/**
 * An area that a model is asked to read. [lines] are indices into the text of the page; an area
 * under glare without recognised words has none. Only [keep] is uploaded, the rest is blanked.
 * [hidden] are the parts of [keep] under glare, where words may be that were not recognised.
 */
@Serializable
data class Region(
    val lines: List<Int>,
    val keep: List<Box>,
    val hidden: List<Box> = emptyList(),
) {
    /** The bounding box of what is uploaded. */
    val box: Box get() = keep.bounds()
}

/** An area with its answers. A [skipped] one is over the limits of a page and is never uploaded. */
@Serializable
data class RegionReading(
    val region: Region,
    val answers: List<Answer> = emptyList(),
    val skipped: Boolean = false,
) {
    /** The latest answer of [step]. */
    fun answer(step: Step): Answer? = answers(step).lastOrNull()

    /** All answers of [step]; errors are none. */
    fun answers(step: Step): List<Answer> = answers.filter { it.step == step && it.finishReason != FAILED_ANSWER }

    fun with(answer: Answer): RegionReading = copy(answers = answers + answer)
}

/**
 * What models read on one rendering of a page. It holds the recognised text [base] that the areas
 * were chosen from, so that the corrected text can be made from it alone. [started] is set when a
 * run takes up the page.
 */
@Serializable
data class ModelPage(
    val renderKey: String,
    val base: PageText,
    val glare: List<Box>,
    val regions: List<RegionReading>,
    val started: Boolean = false,
) {
    /** Whether the report and the PDF have to take this into account. */
    val counts: Boolean get() = started || regions.any { it.skipped || it.answers.isNotEmpty() }
}

internal fun List<Box>.bounds(): Box = Box(minOf { it.left }, minOf { it.top }, maxOf { it.right }, maxOf { it.bottom })

internal val Box.area: Double get() = (right - left).coerceAtLeast(0.0) * (bottom - top).coerceAtLeast(0.0)
