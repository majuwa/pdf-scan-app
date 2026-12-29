package de.majuwa.android.pdfscan.pdf

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.text.Normalizer

private const val VISIBLE_FONT_FILE = "/de/majuwa/android/pdfscan/pdf/NotoSans-Regular.ttf"

private const val TABLE_DIRECTORY = 12
private const val TABLE_ENTRY = 16
private const val CHECKSUM_MAGIC = 0xB1B0AFBAL
private const val SOFT_HYPHEN = '\u00AD'

/** Offsets within tables, as the TrueType specification names them. */
private const val HEAD_ADJUSTMENT = 8
private const val HEAD_UNITS = 18
private const val HEAD_BOX = 36
private const val HEAD_LOCA_FORMAT = 50
private const val MAXP_GLYPHS = 4
private const val HHEA_ASCENT = 4
private const val HHEA_DESCENT = 6
private const val HHEA_METRICS = 34
private const val GLYPH_HEADER = 10

/** Flags of the parts of a composite glyph. */
private const val WORDS = 0x1
private const val SCALE = 0x8
private const val MORE = 0x20
private const val XY_SCALE = 0x40
private const val TWO_BY_TWO = 0x80

/** The box of a glyph in font units, y upwards from the baseline. All zero for a glyph without ink. */
data class GlyphBounds(
    val xMin: Int,
    val yMin: Int,
    val xMax: Int,
    val yMax: Int,
) {
    val empty: Boolean get() = xMin == xMax || yMin == yMax
}

/** The measures of a word set without kerning, in thousandths of the text size. */
data class TextMetrics(
    /** How far the pen moves. */
    val advance: Double,
    /** From the pen position to the first ink. */
    val leftBearing: Double,
    /** From the first to the last ink. */
    val inkWidth: Double,
    val yMin: Double,
    val yMax: Double,
)

/**
 * The parts of a TrueType font with `glyf` outlines that retyping needs: which glyph a character has,
 * how large it is, and a subset of the file with only some glyphs.
 */
class TrueTypeFont(
    private val data: ByteArray,
) {
    private val buffer = ByteBuffer.wrap(data)
    private val tables: Map<String, IntRange> =
        (0 until u16(4)).associate { index ->
            val entry = TABLE_DIRECTORY + index * TABLE_ENTRY
            val tag = String(data, entry, 4, Charsets.US_ASCII)
            val offset = buffer.getInt(entry + 8)
            tag to (offset until offset + buffer.getInt(entry + 12))
        }

    val unitsPerEm: Int = u16(table("head") + HEAD_UNITS)

    /** The box around all glyphs. */
    val box: GlyphBounds = boundsAt(table("head") + HEAD_BOX)
    val ascent: Int = s16(table("hhea") + HHEA_ASCENT)
    val descent: Int = s16(table("hhea") + HHEA_DESCENT)
    val glyphCount: Int = u16(table("maxp") + MAXP_GLYPHS)

    private val metricCount = u16(table("hhea") + HHEA_METRICS)
    private val longLoca = s16(table("head") + HEAD_LOCA_FORMAT) != 0
    private val segments = readSegments()

    /** The glyph of [char], or 0 when the font has none. */
    fun glyph(char: Char): Int = segments.firstNotNullOfOrNull { it.glyph(char.code) } ?: 0

    /** How far the pen moves after [glyph], in font units. */
    fun advance(glyph: Int): Int = u16(table("hmtx") + 4 * minOf(glyph, metricCount - 1))

    fun bounds(glyph: Int): GlyphBounds {
        val range = outline(glyph)
        return if (range.isEmpty()) GlyphBounds(0, 0, 0, 0) else boundsAt(range.first + 2)
    }

    /** The text as it is set: composed, so that "a" with a combining mark is "ä". */
    fun normalise(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

    /**
     * The measures of [text], or null when it has no ink or holds a character that cannot be set:
     * one without a glyph, a control character, a surrogate, a combining mark or a soft hyphen.
     */
    fun measure(text: String): TextMetrics? {
        val composed = normalise(text)
        if (composed.any { !settable(it) }) return null
        var pen = 0
        var left = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MAX_VALUE
        var top = Int.MIN_VALUE
        composed.forEach {
            val glyph = glyph(it)
            val bounds = bounds(glyph)
            if (!bounds.empty) {
                left = minOf(left, pen + bounds.xMin)
                right = maxOf(right, pen + bounds.xMax)
                bottom = minOf(bottom, bounds.yMin)
                top = maxOf(top, bounds.yMax)
            }
            pen += advance(glyph)
        }
        if (right <= left || top <= bottom) return null
        val scale = THOUSANDTHS / unitsPerEm
        return TextMetrics(pen * scale, left * scale, (right - left) * scale, bottom * scale, top * scale)
    }

    private fun settable(char: Char): Boolean =
        !char.isISOControl() && !char.isSurrogate() && char != SOFT_HYPHEN &&
            char.category != CharCategory.NON_SPACING_MARK && char.category != CharCategory.COMBINING_SPACING_MARK &&
            char.category != CharCategory.FORMAT && glyph(char) != 0

    /**
     * A copy of the font with the outlines of [glyphs] and of the glyphs that they are composed of,
     * with every glyph at its number. Tables that a PDF does not need are left out.
     */
    fun subset(glyphs: Set<Int>): ByteArray {
        val kept = closure(glyphs + 0)
        val outlines = ByteArrayOutputStream()
        val places = ByteBuffer.allocate(4 * (glyphCount + 1))
        for (glyph in 0 until glyphCount) {
            places.putInt(outlines.size())
            if (glyph in kept) {
                val range = outline(glyph)
                outlines.write(data, range.first, range.count())
                repeat(padding(range.count())) { outlines.write(0) }
            }
        }
        places.putInt(outlines.size())
        val head = copy("head")
        ByteBuffer.wrap(head).putInt(HEAD_ADJUSTMENT, 0).putShort(HEAD_LOCA_FORMAT, 1)
        val written =
            sortedMapOf(
                "glyf" to outlines.toByteArray(),
                "head" to head,
                "hhea" to copy("hhea"),
                "hmtx" to copy("hmtx"),
                "loca" to places.array(),
                "maxp" to copy("maxp"),
            )
        return assemble(written)
    }

    /** [glyphs] and everything that a composite glyph among them is made of. */
    internal fun closure(glyphs: Set<Int>): Set<Int> {
        val found = mutableSetOf<Int>()
        val open = ArrayDeque(glyphs.filter { it in 0 until glyphCount })
        while (open.isNotEmpty()) {
            val glyph = open.removeFirst()
            if (found.add(glyph)) open.addAll(components(glyph))
        }
        return found
    }

    private fun components(glyph: Int): List<Int> {
        val range = outline(glyph)
        if (range.isEmpty() || s16(range.first) >= 0) return emptyList()
        val parts = mutableListOf<Int>()
        var at = range.first + GLYPH_HEADER
        do {
            val flags = u16(at)
            parts += u16(at + 2)
            at += 4 + (if (flags and WORDS != 0) 4 else 2)
            at +=
                when {
                    flags and SCALE != 0 -> 2
                    flags and XY_SCALE != 0 -> 4
                    flags and TWO_BY_TWO != 0 -> 8
                    else -> 0
                }
        } while (flags and MORE != 0)
        return parts
    }

    /** Where the outline of [glyph] lies in the file; empty for a glyph without ink. */
    internal fun outline(glyph: Int): IntRange {
        val loca = table("loca")
        val start: Int
        val end: Int
        if (longLoca) {
            start = buffer.getInt(loca + 4 * glyph)
            end = buffer.getInt(loca + 4 * glyph + 4)
        } else {
            start = 2 * u16(loca + 2 * glyph)
            end = 2 * u16(loca + 2 * glyph + 2)
        }
        val glyf = table("glyf")
        return glyf + start until glyf + end
    }

    private fun assemble(written: Map<String, ByteArray>): ByteArray {
        val count = written.size
        val power = Integer.highestOneBit(count)
        val start = TABLE_DIRECTORY + count * TABLE_ENTRY
        val size = start + written.values.sumOf { it.size + padding(it.size) }
        val file = ByteBuffer.allocate(size)
        file.putInt(0x00010000).putShort(count.toShort())
        file.putShort((power * TABLE_ENTRY).toShort())
        file.putShort(Integer.numberOfTrailingZeros(power).toShort())
        file.putShort(((count - power) * TABLE_ENTRY).toShort())
        var offset = start
        var adjustment = 0
        written.entries.forEachIndexed { index, (tag, bytes) ->
            val entry = TABLE_DIRECTORY + index * TABLE_ENTRY
            file.position(entry)
            file.put(tag.toByteArray(Charsets.US_ASCII))
            file.putInt(checksum(bytes).toInt()).putInt(offset).putInt(bytes.size)
            file.position(offset)
            file.put(bytes)
            if (tag == "head") adjustment = offset + HEAD_ADJUSTMENT
            offset += bytes.size + padding(bytes.size)
        }
        val result = file.array()
        file.putInt(adjustment, (CHECKSUM_MAGIC - checksum(result)).toInt())
        return result
    }

    private fun readSegments(): List<Segment> {
        val cmap = table("cmap")
        val subtable =
            (0 until u16(cmap + 2))
                .map { cmap + 4 + 8 * it }
                .first { u16(it) == 3 && u16(it + 2) == 1 }
                .let { cmap + buffer.getInt(it + 4) }
        require(u16(subtable) == 4) { "Unsupported character map" }
        val count = u16(subtable + 6) / 2
        val ends = subtable + 14
        val starts = ends + 2 * count + 2
        val deltas = starts + 2 * count
        val offsets = deltas + 2 * count
        return (0 until count).map {
            val rangeAt = offsets + 2 * it
            val range = u16(rangeAt)
            Segment(
                u16(starts + 2 * it),
                u16(ends + 2 * it),
                u16(deltas + 2 * it),
                if (range ==
                    0
                ) {
                    0
                } else {
                    rangeAt + range
                },
            )
        }
    }

    /** One run of characters of the map; [glyphs] is where their numbers are listed, or 0. */
    private inner class Segment(
        val first: Int,
        val last: Int,
        val delta: Int,
        val glyphs: Int,
    ) {
        fun glyph(code: Int): Int? {
            if (code < first || code > last) return null
            if (glyphs == 0) return (code + delta) and 0xFFFF
            val listed = u16(glyphs + 2 * (code - first))
            return if (listed == 0) 0 else (listed + delta) and 0xFFFF
        }
    }

    private fun table(tag: String): Int = tables.getValue(tag).first

    private fun copy(tag: String): ByteArray {
        val range = tables.getValue(tag)
        return data.copyOfRange(range.first, range.last + 1)
    }

    private fun u16(at: Int): Int = buffer.getShort(at).toInt() and 0xFFFF

    private fun s16(at: Int): Int = buffer.getShort(at).toInt()

    private fun boundsAt(at: Int) = GlyphBounds(s16(at), s16(at + 2), s16(at + 4), s16(at + 6))

    companion object {
        private const val THOUSANDTHS = 1000.0

        /** The font of retyped text, Noto Sans Regular, read once. */
        val visible: TrueTypeFont by lazy { TrueTypeFont(visibleFontBytes()) }

        /** The bytes of the font file of retyped text. */
        fun visibleFontBytes(): ByteArray =
            checkNotNull(TrueTypeFont::class.java.getResourceAsStream(VISIBLE_FONT_FILE)) { "The font is missing" }
                .use { it.readBytes() }

        private fun padding(size: Int): Int = (4 - size % 4) % 4

        /** The sum of the big endian words of a table, the last one filled with zeros. */
        internal fun checksum(bytes: ByteArray): Long {
            var sum = 0L
            bytes.indices.forEach { sum += (bytes[it].toLong() and 0xFF) shl (24 - 8 * (it % 4)) }
            return sum and 0xFFFFFFFFL
        }
    }
}
