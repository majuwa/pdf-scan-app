package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.Word
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.DeflaterOutputStream

/** The resource name of the font of the text layer in the content stream. */
internal const val FONT_NAME = "F0"

/** Width of every character of the font in thousandths of the text size; `/DW` of the font. */
internal const val GLYPH_WIDTH = 500

private const val THOUSAND = 1000.0
private const val PERCENT = 100.0
private const val CIDS = 0x10000
private const val ROW = 0x100
private const val RANGES_PER_BLOCK = 100
private const val FONT_FILE = "/de/majuwa/android/pdfscan/pdf/glyphless.ttf"

/** A word as it is written: only the characters that the font can hold, never empty. */
private class Written(
    val text: String,
    val word: Word,
)

/**
 * The operators that put the words of [text] invisibly over a page of [width] x [height] points,
 * or an empty string when there is nothing to write. PDF counts y from the bottom.
 */
internal fun textOperators(
    text: PageText,
    width: Double,
    height: Double,
): String {
    val operators = StringBuilder()
    text.lines.forEach { line ->
        val words = line.words.mapNotNull { written(it) }
        if (words.isEmpty()) return@forEach
        // One size and baseline for the line: word boxes differ with ascenders and descenders, and
        // readers would take words at different heights for different lines.
        val size = median(words.map { it.word.box.bottom - it.word.box.top }) * height
        val baseline = (1 - median(words.map { it.word.box.bottom })) * height
        words.forEachIndexed { index, written ->
            val box = written.word.box
            val boxWidth = (box.right - box.left) * width
            // Stretched so that the word spans its box; the space after it is not part of the box.
            val stretch = PERCENT * boxWidth / (written.text.length * GLYPH_WIDTH / THOUSAND * size)
            val space = if (index < words.lastIndex) " " else ""
            operators
                .append("/$FONT_NAME ${number(size)} Tf ${number(stretch)} Tz ")
                .append("1 0 0 1 ${number(box.left * width)} ${number(baseline)} Tm ")
                .append("<${hex(written.text + space)}> Tj\n")
        }
    }
    return if (operators.isEmpty()) "" else "BT\n3 Tr\n${operators}ET"
}

/** The middle value, or the mean of the two middle ones; [values] is not empty. */
private fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}

private fun written(word: Word): Written? {
    // Characters outside the BMP (surrogates) and control characters have no code in the font.
    val text = word.text.filterNot { it.isISOControl() || it.isSurrogate() }
    val box = word.box
    val visible = box.right > box.left && box.bottom > box.top
    return if (text.isNotEmpty() && visible) Written(text, word) else null
}

internal fun number(value: Double): String = String.format(Locale.ROOT, "%.4f", value)

private fun hex(text: String): String = text.map { it.code.toString(16).padStart(4, '0') }.joinToString("")

/** The glyphless TrueType font: one empty glyph that is half as wide as the text size. */
internal fun glyphlessFont(): ByteArray =
    checkNotNull(TextLayerResources::class.java.getResourceAsStream(FONT_FILE)) { "The font is missing" }
        .use { it.readBytes() }

private object TextLayerResources

/** Maps every CID to glyph 1, compressed for `/FlateDecode`. */
internal fun cidToGidMap(): ByteArray {
    val map = ByteArray(2 * CIDS)
    for (cid in 0 until CIDS) map[2 * cid + 1] = 1
    val output = ByteArrayOutputStream()
    DeflaterOutputStream(output).use { it.write(map) }
    return output.toByteArray()
}

/** The CMap that says that every CID is the UTF-16 code of its character. */
internal fun toUnicodeMap(): String {
    // A range must not cross the first byte, and a block holds at most 100 of them.
    val blocks =
        (0 until CIDS step ROW).chunked(RANGES_PER_BLOCK).joinToString("") { rows ->
            val ranges =
                rows.joinToString("") { first ->
                    "<${hex4(first)}> <${hex4(first + ROW - 1)}> <${hex4(first)}>\n"
                }
            "${rows.size} beginbfrange\n${ranges}endbfrange\n"
        }
    return "/CIDInit /ProcSet findresource begin\n" +
        "12 dict begin\nbegincmap\n" +
        "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n" +
        "/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n" +
        "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n" +
        blocks +
        "endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend"
}

private fun hex4(value: Int): String = value.toString(16).padStart(4, '0')
