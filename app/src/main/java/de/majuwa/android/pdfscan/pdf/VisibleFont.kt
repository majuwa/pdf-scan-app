package de.majuwa.android.pdfscan.pdf

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

/** Type0, CIDFontType2, descriptor, font file and Unicode map. */
internal const val VISIBLE_FONT_OBJECTS = 5

private const val CHARS_PER_BLOCK = 100
private const val TAG_LENGTH = 6
private const val LETTERS = 26
private const val THOUSAND = 1000

/** One object of the font: its dictionary, and its stream data for a stream. */
internal class FontObject(
    val body: String,
    val data: ByteArray? = null,
)

/**
 * The objects of the font of retyped words, numbered from [first] on, with a subset that holds
 * [glyphs]. Glyph numbers are the codes of the text, so no map from codes to glyphs is needed.
 */
internal fun visibleFontObjects(
    first: Int,
    glyphs: Map<Int, Char>,
    font: TrueTypeFont,
): List<FontObject> {
    val used = glyphs.keys.sorted()
    val name = "${subsetTag(used)}+NotoSans-Regular"
    val cidFont = first + 1
    val descriptor = cidFont + 1
    val file = descriptor + 1
    val unicode = file + 1

    fun scaled(value: Int) = value * THOUSAND / font.unitsPerEm
    val widths = used.joinToString(" ") { "$it [${scaled(font.advance(it))}]" }
    val box = font.box
    val program = font.subset(glyphs.keys)
    return listOf(
        FontObject(
            "<< /Type /Font /Subtype /Type0 /BaseFont /$name /Encoding /Identity-H " +
                "/DescendantFonts [$cidFont 0 R] /ToUnicode $unicode 0 R >>",
        ),
        FontObject(
            "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /$name " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
                "/FontDescriptor $descriptor 0 R /DW 0 /W [$widths] /CIDToGIDMap /Identity >>",
        ),
        FontObject(
            "<< /Type /FontDescriptor /FontName /$name /Flags 4 " +
                "/FontBBox [${scaled(box.xMin)} ${scaled(box.yMin)} ${scaled(box.xMax)} ${scaled(box.yMax)}] " +
                "/ItalicAngle 0 /Ascent ${scaled(font.ascent)} /Descent ${scaled(font.descent)} " +
                "/CapHeight ${scaled(font.bounds(font.glyph('H')).yMax)} /StemV 80 /FontFile2 $file 0 R >>",
        ),
        FontObject("/Filter /FlateDecode /Length1 ${program.size}", deflated(program)),
        FontObject("", visibleUnicodeMap(glyphs).toByteArray(Charsets.US_ASCII)),
    )
}

private fun deflated(bytes: ByteArray): ByteArray {
    val output = ByteArrayOutputStream()
    DeflaterOutputStream(output).use { it.write(bytes) }
    return output.toByteArray()
}

/** Six capitals that differ between subsets with other glyphs. */
private fun subsetTag(glyphs: List<Int>): String {
    var value = glyphs.fold(0L) { hash, glyph -> (hash * 31 + glyph) and 0x7FFFFFFFFFFL }
    return String(
        CharArray(TAG_LENGTH) {
            val letter = 'A' + (value % LETTERS).toInt()
            value /= LETTERS
            letter
        },
    )
}

/** The CMap that says which character each glyph stands for. */
internal fun visibleUnicodeMap(glyphs: Map<Int, Char>): String {
    val blocks =
        glyphs.keys.sorted().chunked(CHARS_PER_BLOCK).joinToString("") { block ->
            val lines = block.joinToString("") { "<${hex4(it)}> <${hex4(glyphs.getValue(it).code)}>\n" }
            "${block.size} beginbfchar\n${lines}endbfchar\n"
        }
    return "/CIDInit /ProcSet findresource begin\n" +
        "12 dict begin\nbegincmap\n" +
        "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n" +
        "/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n" +
        "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n" +
        blocks +
        "endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend"
}
