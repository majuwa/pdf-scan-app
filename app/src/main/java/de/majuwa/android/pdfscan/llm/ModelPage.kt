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

/**
 * An area that a model is asked to read. [lines] are indices into the text of the page; an area
 * under glare without recognised words has none. Only [keep] is uploaded, the rest is blanked.
 */
@Serializable
data class Region(
    val lines: List<Int>,
    val keep: List<Box>,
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
    fun answer(step: Step): Answer? = answers.firstOrNull { it.step == step }

    fun with(answer: Answer): RegionReading = copy(answers = answers + answer)
}

/**
 * What models read on one rendering of a page. It holds the recognised text [base] that the areas
 * were chosen from, so that the corrected text can be made from it alone. [started] is false until
 * something of the page is asked for.
 */
@Serializable
data class ModelPage(
    val renderKey: String,
    val base: PageText,
    val glare: List<Box>,
    val regions: List<RegionReading>,
    val started: Boolean = false,
)

internal fun List<Box>.bounds(): Box = Box(minOf { it.left }, minOf { it.top }, maxOf { it.right }, maxOf { it.bottom })

internal val Box.area: Double get() = (right - left).coerceAtLeast(0.0) * (bottom - top).coerceAtLeast(0.0)
