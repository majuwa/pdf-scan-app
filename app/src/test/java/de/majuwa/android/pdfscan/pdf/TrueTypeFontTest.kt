package de.majuwa.android.pdfscan.pdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.security.MessageDigest

class TrueTypeFontTest {
    private val font = TrueTypeFont.visible

    @Test
    fun `the font is the pinned file`() {
        val bytes = TrueTypeFont.visibleFontBytes()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        assertEquals(431_364, bytes.size)
        assertEquals("f3961a9cde016d41a4879aecda1474d3a36d6bf54fa0e4643de029cc2248b0e8", hash)
    }

    @Test
    fun `characters have their glyphs and advances`() {
        val found = "Ä€a".map { font.glyph(it) to font.advance(font.glyph(it)) }

        assertEquals(listOf(134 to 639, 538 to 572, 68 to 561), found)
        assertEquals(0, font.glyph('\u4E00'))
        assertEquals(1000, font.unitsPerEm)
    }

    @Test
    fun `text that cannot be set has no measures`() {
        listOf("a\u4E00", "Trenn\u00ADung", "a\u0007", "\uD83D\uDE00", "q\u0301", " ", "").forEach {
            assertNull(it, font.measure(it))
        }
        assertEquals(font.measure("\u00C4"), font.measure("A\u0308"))
        assertNotNull(font.measure("Größe„“"))
    }

    @Test
    fun `measures are the ink and the pen in thousandths`() {
        val bounds = font.bounds(font.glyph('a'))
        val single = checkNotNull(font.measure("a"))
        val double = checkNotNull(font.measure("aa"))

        assertEquals(561.0, single.advance, 0.0)
        assertEquals(bounds.xMin.toDouble(), single.leftBearing, 0.0)
        assertEquals(561.0 + bounds.xMax - bounds.xMin, double.inkWidth, 0.0)
    }

    @Test
    fun `a subset holds the used glyphs and their components, and its checksums are right`() {
        val umlaut = font.glyph('Ä')
        val bytes = font.subset(setOf(umlaut))
        val subset = TrueTypeFontSubset(bytes)
        val kept = font.closure(setOf(0, umlaut))

        assertTrue(kept.size > 2)
        (0 until font.glyphCount).forEach {
            assertEquals("glyph $it", it in kept && !font.outline(it).isEmpty(), subset.length(it) > 0)
        }
        kept.forEach {
            val range = font.outline(it)
            val original = TrueTypeFont.visibleFontBytes().copyOfRange(range.first, range.last + 1)
            assertArrayEquals("glyph $it", original, subset.outline(bytes, it).copyOf(original.size))
        }
        // The widths are copied as they are.
        val hmtx = subset.tables.getValue("hmtx")
        val widths = ByteBuffer.wrap(bytes, hmtx.second, hmtx.third)
        assertEquals(font.advance(umlaut), widths.getShort(hmtx.second + 4 * umlaut).toInt())
        assertEquals(0xB1B0AFBAL, TrueTypeFont.checksum(bytes))
        assertTrue(bytes.size < 50_000)
        subset.tables.forEach { (tag, table) ->
            val data = bytes.copyOfRange(table.second, table.second + table.third)
            // The sum of the head table is taken without the adjustment of the whole file.
            if (tag == "head") ByteBuffer.wrap(data).putInt(8, 0)
            assertEquals(tag, table.first, TrueTypeFont.checksum(data).toInt())
        }
    }
}

/** The table directory and the glyph places of a written subset, which has no character map. */
private class TrueTypeFontSubset(
    bytes: ByteArray,
) {
    private val buffer = ByteBuffer.wrap(bytes)

    /** Checksum, offset and length by tag. */
    val tables =
        (0 until buffer.getShort(4).toInt()).associate { index ->
            val entry = 12 + 16 * index
            val tag = String(bytes, entry, 4, Charsets.US_ASCII)
            tag to Triple(buffer.getInt(entry + 4), buffer.getInt(entry + 8), buffer.getInt(entry + 12))
        }

    fun outline(
        bytes: ByteArray,
        glyph: Int,
    ): ByteArray {
        val start = tables.getValue("glyf").second + buffer.getInt(tables.getValue("loca").second + 4 * glyph)
        return bytes.copyOfRange(start, start + length(glyph))
    }

    fun length(glyph: Int): Int {
        val loca = tables.getValue("loca").second
        return buffer.getInt(loca + 4 * glyph + 4) - buffer.getInt(loca + 4 * glyph)
    }
}
