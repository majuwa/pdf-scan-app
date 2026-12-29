package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.Face
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetLine
import de.majuwa.android.pdfscan.text.SetPage
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.DeflaterOutputStream

/** The resource name of the font of the text layer in the content stream. */
internal const val FONT_NAME = "F0"

/** The resource name of the font of retyped words. */
internal const val VISIBLE_FONT_NAME = "F1"
private const val CHANNEL = 255.0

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
    text.lines.forEach { appendLine(operators, it, width, height) }
    return if (operators.isEmpty()) "" else "BT\n3 Tr\n${operators}ET"
}

/** The invisible words of one line, as for a page that is a picture. */
private fun appendLine(
    operators: StringBuilder,
    line: TextLine,
    width: Double,
    height: Double,
) {
    val words = line.words.mapNotNull { written(it) }
    if (words.isEmpty()) return
    // One size and baseline for the line: word boxes differ with ascenders and descenders, and
    // readers would take words at different heights for different lines.
    val size = median(words.map { it.word.box.bottom - it.word.box.top }) * height
    val baseline = (1 - median(words.map { it.word.box.bottom })) * height
    words.forEachIndexed { index, written ->
        val box = written.word.box
        val space = if (index < words.lastIndex) " " else ""
        appendInvisible(
            operators,
            written.text,
            space,
            box.left * width,
            (box.right - box.left) * width,
            baseline,
            size,
        )
    }
}

private fun appendInvisible(
    operators: StringBuilder,
    text: String,
    space: String,
    left: Double,
    boxWidth: Double,
    baseline: Double,
    size: Double,
) {
    // Stretched so that the word spans its box; the space after it is not part of the box.
    val stretch = PERCENT * boxWidth / (text.length * GLYPH_WIDTH / THOUSAND * size)
    operators
        .append("/$FONT_NAME ${number(size)} Tf ${number(stretch)} Tz ")
        .append("1 0 0 1 ${number(left)} ${number(baseline)} Tm ")
        .append("<${hex(text + space)}> Tj\n")
}

/** What the content of a retyped page needs. */
internal class SetOperators(
    val operators: String,
    val invisible: Boolean,
    /** The glyphs of the visible words with the character that uses each. */
    val glyphs: Map<Int, Char>,
)

/**
 * The text of a retyped page in reading order: retyped words in [font], filled in their colour, the
 * others invisibly over the picture that shows them.
 */
internal fun setOperators(
    set: SetPage,
    width: Double,
    height: Double,
    font: TrueTypeFont,
): SetOperators {
    val operators = StringBuilder()
    val glyphs = linkedMapOf<Int, Char>()
    var invisible = false
    set.lines.forEach { line ->
        if (line.words.all { it.face == null }) {
            val before = operators.length
            val words = TextLine(line.words.map { it.word })
            if (words.words.any { written(it) != null }) operators.append("3 Tr\n")
            appendLine(operators, words, width, height)
            invisible = invisible || operators.length > before
        } else {
            invisible = appendSetLine(operators, line, width, height, font, glyphs) || invisible
        }
    }
    val content = if (operators.isEmpty()) "" else "BT\n${operators}ET"
    return SetOperators(content, invisible, glyphs)
}

/** Says whether the line has invisible words. */
private fun appendSetLine(
    operators: StringBuilder,
    line: SetLine,
    width: Double,
    height: Double,
    font: TrueTypeFont,
    glyphs: MutableMap<Int, Char>,
): Boolean {
    var invisible = false
    val words = line.words.filter { it.face != null || written(it.word) != null }
    words.forEachIndexed { index, word ->
        val space = if (index < words.lastIndex) " " else ""
        val face = word.face
        val baseline = (1 - word.baseline) * height
        if (face == null) {
            invisible = true
            operators.append("3 Tr\n")
            val text = checkNotNull(written(word.word)).text
            appendInvisible(operators, text, space, word.left * width, word.width * width, baseline, line.size * height)
        } else {
            val text = font.normalise(word.word.text) + space
            appendVisible(operators, face, text, font, glyphs)
            val size = line.size * height
            operators
                .append("/$VISIBLE_FONT_NAME ${number(size)} Tf ${number(PERCENT * face.stretch)} Tz ")
                .append("1 0 0 1 ${number(word.left * width)} ${number(baseline)} Tm ")
                .append("<${text.map { hex4(font.glyph(it)) }.joinToString("")}> Tj\n")
        }
    }
    return invisible
}

/** Sets the colour for a retyped word and notes its glyphs. */
private fun appendVisible(
    operators: StringBuilder,
    face: Face,
    text: String,
    font: TrueTypeFont,
    glyphs: MutableMap<Int, Char>,
) {
    text.forEach { glyphs.putIfAbsent(font.glyph(it), it) }
    val colour = listOf(16, 8, 0).joinToString(" ") { number((face.colour shr it and 0xFF) / CHANNEL) }
    operators.append("0 Tr $colour rg\n")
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

internal fun hex4(value: Int): String = value.toString(16).padStart(4, '0')
