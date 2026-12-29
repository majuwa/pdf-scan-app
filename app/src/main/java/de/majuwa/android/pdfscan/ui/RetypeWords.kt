package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.activeRebuild
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.SetPage

/** What the preview shows of a word. */
enum class WordState {
    /** Set as text. */
    TYPED,

    /** The user put its picture back. */
    PUT_BACK,

    /** The picture shows it because retyping it was not safe. */
    PICTURE,
}

data class PreviewWord(
    val text: String,
    val box: Box,
    val state: WordState,
)

/** The words of [set] by line, with what became of each; [keep] are the boxes that the user put back. */
fun previewWords(
    set: SetPage,
    keep: List<Box>,
): List<List<PreviewWord>> =
    set.lines.map { line ->
        line.words.map { placed ->
            val box = placed.word.box
            val kept =
                keep.any {
                    (it.left + it.right) / 2 in box.left..box.right && (it.top + it.bottom) / 2 in box.top..box.bottom
                }
            val state =
                when {
                    placed.face != null -> WordState.TYPED
                    kept -> WordState.PUT_BACK
                    else -> WordState.PICTURE
                }
            PreviewWord(placed.word.text, box, state)
        }
    }

/** The word under the point ([x], [y]), in fractions of the page, that a tap can change, or null. */
fun tappedWord(
    words: List<List<PreviewWord>>,
    x: Double,
    y: Double,
): PreviewWord? =
    words.asSequence().flatten().firstOrNull {
        it.state != WordState.PICTURE && x in it.box.left..it.box.right && y in it.box.top..it.box.bottom
    }

/** The numbers, from 1, of the pages whose retyped text goes into the export. */
fun retypedPages(draft: Draft): List<Int> =
    draft.pages.indices
        .filter { draft.pages[it].activeRebuild(draft.format) != null }
        .map { it + 1 }
