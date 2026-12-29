package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.llm.Corrected
import de.majuwa.android.pdfscan.text.PageText

/**
 * Whether a word of [text], by line and place, was read by the recognition and no model doubts it.
 * [recognised] is the text of the recognition and [model] what models made of it, or null. A word that
 * a model listed, changed or moved is not certain, so asking a model can only take words away.
 */
fun certainWords(
    text: PageText,
    recognised: PageText?,
    model: Corrected?,
): (Int, Int) -> Boolean {
    if (model == null) return { _, _ -> true }
    val read =
        recognised
            ?.lines
            .orEmpty()
            .flatMap { it.words }
            .toSet()
    return { line, word ->
        model.listed.getOrNull(line)?.getOrNull(word) == false && text.lines[line].words[word] in read
    }
}

/**
 * Why a page cannot be retyped before its words are looked at, or null. [paper] is the model of the
 * paper white, null with the correction off; without paper white, blank paper cannot be told.
 */
fun hindrance(
    paper: CorrectionModel?,
    text: PageText?,
): Fallback? =
    when {
        paper == null || paper == CorrectionModel.NONE -> Fallback.NO_PAPER
        text == null -> Fallback.NO_TEXT
        else -> null
    }
