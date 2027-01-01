package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.retype
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.Face
import de.majuwa.android.pdfscan.text.SetLine
import de.majuwa.android.pdfscan.text.SetPage
import de.majuwa.android.pdfscan.text.SetWord
import de.majuwa.android.pdfscan.text.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetypeWordsTest {
    private fun box(left: Double) = Box(left, 0.1, left + 0.2, 0.15)

    private fun word(
        text: String,
        left: Double,
        face: Face?,
    ) = SetWord(Word(text, box(left), 1f), left, 0.15, 0.2, face)

    private val face = Face(0.05, 1.0, 0)
    private val set =
        SetPage(listOf(SetLine(listOf(word("a", 0.0, face), word("b", 0.3, null), word("c", 0.6, null)), 0.05)))
    private val words = previewWords(set, listOf(box(0.3)))

    @Test
    fun `each word is typed, put back or a picture`() {
        assertEquals(
            listOf(WordState.TYPED, WordState.PUT_BACK, WordState.PICTURE),
            words.single().map { it.state },
        )
    }

    @Test
    fun `a tap finds the words that can be changed`() {
        assertEquals("a", tappedWord(words, 0.1, 0.12)?.text)
        assertEquals("b", tappedWord(words, 0.4, 0.12)?.text)
        assertNull(tappedWord(words, 0.7, 0.12))
        assertNull(tappedWord(words, 0.1, 0.5))
    }

    @Test
    fun `the export question names the pages that are retyped as they look now`() {
        val pages = listOf(Page("a"), Page("b"), Page("c"))
        val format = Draft().format
        val draft =
            Draft(
                pages =
                    listOf(
                        pages[0],
                        pages[1].retype(true, format),
                        pages[2].retype(true, format).copy(quarterTurns = 1),
                    ),
            )

        assertEquals(listOf(2), retypedPages(draft))
    }
}
