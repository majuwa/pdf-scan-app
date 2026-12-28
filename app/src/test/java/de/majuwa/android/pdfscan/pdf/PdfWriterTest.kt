package de.majuwa.android.pdfscan.pdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Locale

class PdfWriterTest {
    /** Not real JPEGs: the writer must store any bytes unchanged. */
    private val images = List(3) { page -> ByteArray(600) { (it * 7 + page).toByte() } }
    private val sizes = listOf(210.0 to 297.0, 297.0 to 210.0, 148.0 to 210.0)

    private fun document(): ByteArray {
        val output = ByteArrayOutputStream()
        val writer = PdfWriter(output)
        images.zip(sizes).forEach { (jpeg, size) -> writer.addPage(jpeg, 20, 30, size.first, size.second) }
        writer.finish()
        return output.toByteArray()
    }

    /** One character per byte, so that positions are byte offsets. */
    private val text = String(document(), Charsets.ISO_8859_1)

    private fun body(number: Int): String = text.substringAfter("\n$number 0 obj\n").substringBefore("endobj")

    private fun pageNumbers(): List<Int> {
        val kids = Regex("/Kids \\[([^]]*)]").find(text)!!.groupValues[1]
        return Regex("(\\d+) 0 R").findAll(kids).map { it.groupValues[1].toInt() }.toList()
    }

    @Test
    fun everyCrossReferenceOffsetPointsAtItsObject() {
        val table = text.substringAfter("startxref\n").substringBefore('\n').toInt()
        val lines = text.substring(table).split('\n')
        assertEquals("xref", lines[0])
        val count = lines[1].substringAfter(' ').toInt()
        assertEquals(1 + 2 + 3 * images.size, count)
        assertEquals("0000000000 65535 f ", lines[2])
        for (number in 1 until count) {
            val entry = lines[2 + number]
            assertTrue(entry.matches(Regex("\\d{10} 00000 n ")))
            assertTrue(text.startsWith("$number 0 obj\n", entry.take(10).toInt()))
        }
        assertTrue(text.contains("/Size $count /Root 1 0 R"))
        assertTrue(text.endsWith("%%EOF\n"))
    }

    @Test
    fun pagesAreCountedAndKeptInOrder() {
        assertTrue(text.contains("/Count 3"))
        val pages = pageNumbers()
        assertEquals(3, pages.size)
        pages.forEachIndexed { index, page ->
            val image = Regex("/Im0 (\\d+) 0 R").find(body(page))!!.groupValues[1].toInt()
            val stored = text.substringAfter("\n$image 0 obj\n").substringAfter("stream\n").take(600)
            assertArrayEquals(images[index], stored.toByteArray(Charsets.ISO_8859_1))
            assertTrue(body(image).contains("/Width 20 /Height 30"))
            assertTrue(body(image).contains("/ColorSpace /DeviceRGB"))
            assertTrue(body(image).contains("/Filter /DCTDecode /Length 600"))
        }
    }

    @Test
    fun pageSizeIsInPointsAndFilledByTheImage() {
        val expected = listOf("595.2756 841.8898", "841.8898 595.2756", "419.5276 595.2756")
        pageNumbers().zip(expected).forEach { (page, size) ->
            assertTrue(body(page).contains("/MediaBox [0 0 $size]"))
            val content = Regex("/Contents (\\d+) 0 R").find(body(page))!!.groupValues[1].toInt()
            val (width, height) = size.split(' ')
            assertTrue(body(content).contains("q $width 0 0 $height 0 0 cm /Im0 Do Q"))
        }
    }

    @Test
    fun outputDoesNotDependOnTheLocale() {
        val expected = document()
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertArrayEquals(expected, document())
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun emptyOrFinishedDocumentsAreRefused() {
        assertThrows(IllegalStateException::class.java) { PdfWriter(ByteArrayOutputStream()).finish() }
        val writer = PdfWriter(ByteArrayOutputStream())
        writer.addPage(images[0], 20, 30, 210.0, 297.0)
        writer.finish()
        assertThrows(IllegalStateException::class.java) { writer.addPage(images[0], 20, 30, 210.0, 297.0) }
    }
}
