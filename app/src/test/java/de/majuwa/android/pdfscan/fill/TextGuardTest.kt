package de.majuwa.android.pdfscan.fill

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import org.junit.Assert.assertEquals
import org.junit.Test

private const val ASPECT = 0.7

class TextGuardTest {
    private fun line(
        left: Double,
        top: Double,
        right: Double,
        block: Int = 0,
        height: Double = 0.02,
    ) = TextLine(listOf(Word("Wort", Box(left, top, right, top + height), 0.9f)), block)

    private fun free(
        area: Box,
        vararg texts: PageText,
    ) = awayFromText(listOf(area), texts.toList(), ASPECT).size

    private val spot = Box(0.4, 0.5, 0.5, 0.55)

    @Test
    fun `an area far from all text is free`() {
        assertEquals(1, free(spot, PageText(listOf(line(0.1, 0.1, 0.9)))))
    }

    @Test
    fun `without text nothing is filled`() {
        assertEquals(0, free(spot))
        assertEquals(0, free(spot, PageText()))
        assertEquals(0, free(spot, PageText(listOf(TextLine(emptyList())))))
    }

    @Test
    fun `an area between two lines of a paragraph is kept`() {
        val text = PageText(listOf(line(0.1, 0.40, 0.9), line(0.1, 0.62, 0.9)))

        assertEquals(0, free(spot, text))
    }

    @Test
    fun `an area beside a word is kept`() {
        assertEquals(0, free(spot, PageText(listOf(line(0.3, 0.515, 0.37)))))
        assertEquals(0, free(spot, PageText(listOf(line(0.54, 0.515, 0.6)))))
    }

    @Test
    fun `an area just below the last line is kept`() {
        assertEquals(0, free(spot, PageText(listOf(line(0.1, 0.45, 0.9)))))
    }

    @Test
    fun `a word that only a model found counts`() {
        val recognised = PageText(listOf(line(0.1, 0.1, 0.9)))
        val read = PageText(listOf(line(0.1, 0.1, 0.9), line(0.42, 0.52, 0.48, block = 1)))

        assertEquals(0, free(spot, recognised, read))
    }

    @Test
    fun `a word that only the recognition has counts`() {
        val recognised = PageText(listOf(line(0.42, 0.52, 0.48)))
        val read = PageText(listOf(line(0.1, 0.1, 0.9)))

        assertEquals(0, free(spot, recognised, read))
    }

    @Test
    fun `an area inside the outline of a block is kept`() {
        val block = PageText(listOf(line(0.1, 0.2, 0.9), line(0.1, 0.8, 0.2)))

        assertEquals(0, free(spot, block))
    }
}
