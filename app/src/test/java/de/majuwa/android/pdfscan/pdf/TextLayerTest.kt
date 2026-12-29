package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.InflaterInputStream

private const val WIDTH = 100.0
private const val HEIGHT = 200.0

class TextLayerTest {
    private fun word(
        text: String,
        box: Box = Box(0.1, 0.2, 0.5, 0.25),
    ) = Word(text, box, 1f)

    private fun operators(vararg words: Word) = textOperators(PageText(listOf(TextLine(words.toList()))), WIDTH, HEIGHT)

    private fun document(vararg pages: PageText): String {
        val output = ByteArrayOutputStream()
        val writer = PdfWriter(output)
        pages.forEach { writer.addPage(ByteArray(10), 20, 30, 210.0, 297.0, it) }
        writer.finish()
        return output.toByteArray().toString(Charsets.ISO_8859_1)
    }

    private val hello = PageText(listOf(TextLine(listOf(word("Hi")))))

    @Test
    fun `a word is invisible, at the bottom of its box counted from below, and as wide as it`() {
        // 10 points high, 40 wide; two characters of 5 points each are stretched four times.
        assertEquals(
            "BT\n3 Tr\n/F0 10.0000 Tf 400.0000 Tz 1 0 0 1 10.0000 150.0000 Tm <00480069> Tj\nET",
            operators(word("Hi")),
        )
    }

    @Test
    fun `the words of a line share one size and baseline, taken from the middle`() {
        val result =
            operators(
                word("ace", Box(0.1, 0.22, 0.2, 0.25)),
                word("Tal", Box(0.3, 0.20, 0.4, 0.25)),
                word("gyp", Box(0.5, 0.22, 0.6, 0.27)),
            )

        // Heights 6, 10 and 10 points; bottoms 0.25, 0.25 and 0.27.
        val matrices = Regex("/F0 (\\S+) Tf \\S+ Tz 1 0 0 1 (\\S+) (\\S+) Tm").findAll(result).toList()
        assertEquals(listOf("10.0000", "10.0000", "10.0000"), matrices.map { it.groupValues[1] })
        assertEquals(listOf("10.0000", "30.0000", "50.0000"), matrices.map { it.groupValues[2] })
        assertEquals(listOf("150.0000", "150.0000", "150.0000"), matrices.map { it.groupValues[3] })
    }

    @Test
    fun `a space follows each word but the last and does not count for the width`() {
        val result = operators(word("Hi"), word("Du"))

        assertTrue(result.contains("400.0000 Tz 1 0 0 1 10.0000 150.0000 Tm <004800690020> Tj"))
        assertTrue(result.contains("<00440075> Tj"))
    }

    @Test
    fun `characters that the font cannot hold are dropped before the width is measured`() {
        val result = operators(word("H\uD83D\uDE00\u0007i"))

        assertTrue(result.contains("400.0000 Tz"))
        assertTrue(result.contains("<00480069> Tj"))
    }

    @Test
    fun `empty words and boxes without area are skipped`() {
        val result =
            operators(
                word(""),
                word("\u0000"),
                word("flat", Box(0.1, 0.2, 0.5, 0.2)),
                word("thin", Box(0.1, 0.2, 0.1, 0.3)),
            )

        assertEquals("", result)
    }

    @Test
    fun `the last written word has no space, also when a later one is skipped`() {
        assertTrue(operators(word("Hi"), word("")).contains("<00480069> Tj"))
    }

    @Test
    fun `numbers do not depend on the locale`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertFalse(operators(word("Hi")).contains(','))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `the font is written once and only the pages with words use it`() {
        val pdf = document(PageText(), hello, hello)

        assertEquals(1, Regex("/Subtype /Type0").findAll(pdf).count())
        assertEquals(1, Regex("/Subtype /CIDFontType2").findAll(pdf).count())
        assertEquals(2, Regex("/Font << /F0 \\d+ 0 R >>").findAll(pdf).count())
        assertTrue(pdf.contains("/Encoding /Identity-H"))
        assertTrue(pdf.contains("/ToUnicode"))
    }

    @Test
    fun `a file without words has no font`() {
        assertFalse(document(PageText()).contains("/Font"))
    }

    @Test
    fun `every cross-reference offset points at its object also with the font`() {
        val pdf = document(PageText(), hello, hello)
        val table = pdf.substringAfter("startxref\n").substringBefore('\n').toInt()
        val lines = pdf.substring(table).split('\n')
        val count = lines[1].substringAfter(' ').toInt()

        assertEquals(1 + 2 + 3 * 3 + 6, count)
        for (number in 1 until count) {
            assertTrue(pdf.startsWith("$number 0 obj\n", lines[2 + number].take(10).toInt()))
        }
    }

    /** The hash of this file as the writer made it before there were retyped pages. */
    @Test
    fun `a file without retyped pages is byte for byte as before`() {
        val pdf = document(PageText(), hello, hello).toByteArray(Charsets.ISO_8859_1)
        val hash = MessageDigest.getInstance("SHA-256").digest(pdf).joinToString("") { "%02x".format(it) }

        assertEquals("5a7c71409d39e9950b62ef8df16c997d8b4141339e044b67ea05c298a676e4a3", hash)
    }

    @Test
    fun `the embedded font is a small TrueType file`() {
        val font = glyphlessFont()

        assertTrue(font.size < 1000)
        assertArrayEquals(byteArrayOf(0, 1, 0, 0), font.copyOf(4))
    }

    @Test
    fun `every CID is drawn with glyph 1`() {
        val map = InflaterInputStream(cidToGidMap().inputStream()).use { it.readBytes() }

        assertEquals(2 * 0x10000, map.size)
        assertTrue(map.indices.all { map[it] == (it % 2).toByte() })
    }

    @Test
    fun `every code has its character in the unicode map`() {
        val ranges = Regex("<(....)> <(....)> <(....)>").findAll(toUnicodeMap()).toList()

        assertEquals(256, ranges.size)
        ranges.forEachIndexed { row, match ->
            val (first, last, target) = match.destructured
            assertEquals(row * 256, first.toInt(16))
            assertEquals(row * 256 + 255, last.toInt(16))
            assertEquals(first, target)
        }
    }
}
