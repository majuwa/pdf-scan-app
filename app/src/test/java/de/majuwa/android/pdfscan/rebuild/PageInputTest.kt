package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.llm.Corrected
import de.majuwa.android.pdfscan.llm.line
import de.majuwa.android.pdfscan.llm.page
import org.junit.Assert.assertEquals
import org.junit.Test

class PageInputTest {
    private val recognised = page(line("eins zwei drei", 0.1))

    private fun model(listed: List<Boolean>) =
        Corrected(recognised, emptyList(), emptyList(), emptyList(), emptyList(), listOf(listed))

    @Test
    fun `without a model every word is certain`() {
        assertEquals(true, certainWords(recognised, recognised, null)(0, 0))
    }

    @Test
    fun `listed, changed and moved words are not certain`() {
        val changed = page(line("eins Zwei drei", 0.1))
        val moved = page(line("eins zwei drei", 0.2))
        val listed = model(listOf(false, true, false))

        assertEquals(listOf(true, false, true), (0..2).map { certainWords(recognised, recognised, listed)(0, it) })
        assertEquals(false, certainWords(changed, recognised, model(listOf(false, false, false)))(0, 1))
        assertEquals(false, certainWords(moved, recognised, model(listOf(false, false, false)))(0, 0))
        assertEquals(false, certainWords(recognised, null, model(listOf(false, false, false)))(0, 0))
    }

    @Test
    fun `without paper white or without text nothing is retyped`() {
        assertEquals(Fallback.NO_PAPER, hindrance(null, recognised))
        assertEquals(Fallback.NO_PAPER, hindrance(CorrectionModel.NONE, recognised))
        assertEquals(Fallback.NO_TEXT, hindrance(CorrectionModel.PLANE, null))
        assertEquals(null, hindrance(CorrectionModel.UNIFORM, recognised))
    }
}
