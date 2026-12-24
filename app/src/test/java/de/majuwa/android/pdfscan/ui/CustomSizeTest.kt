package de.majuwa.android.pdfscan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomSizeTest {
    @Test
    fun `whole and decimal numbers with point or comma are read`() {
        assertEquals(210.0, parseSide("210"))
        assertEquals(148.5, parseSide("148.5"))
        assertEquals(148.5, parseSide(" 148,5 "))
        assertEquals(50.0, parseSide("50"))
        assertEquals(500.0, parseSide("500"))
    }

    @Test
    fun `sizes out of range are refused`() {
        assertNull(parseSide("49,9"))
        assertNull(parseSide("500.1"))
        assertNull(parseSide("0"))
    }

    @Test
    fun `text that is not a number is refused`() {
        for (text in listOf(
            "",
            " ",
            "abc",
            "-100",
            "1e2",
            "100f",
            "NaN",
            "1.000,5",
            "\u0662\u0661\u0660",
            "\uFF12\uFF11\uFF10",
        )) {
            assertNull(text, parseSide(text))
        }
    }

    private fun assertEquals(
        expected: Double,
        actual: Double?,
    ) = assertEquals(expected, actual ?: Double.NaN, 1e-9)
}
