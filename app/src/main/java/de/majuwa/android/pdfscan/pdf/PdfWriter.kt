package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetPage
import java.io.OutputStream

private const val CATALOG = 1
private const val PAGE_TREE = 2
private const val OBJECTS_PER_PAGE = 3
private const val FONT_OBJECTS = 6
private const val POINTS_PER_INCH = 72.0
private const val MM_PER_INCH = 25.4

/**
 * Writes a PDF with one JPEG per page and an invisible text layer, and on retyped pages visible text,
 * straight to [output], keeping only the object offsets and the used glyphs in memory. The caller adds the
 * pages, calls [finish] and closes the stream.
 * The file carries no document information, so nothing about the source photos gets in.
 */
class PdfWriter(
    private val output: OutputStream,
) {
    /** Byte offset of object n at index n - 1; the catalog and page tree are written last. */
    private val offsets = mutableListOf(0L, 0L)
    private val pages = mutableListOf<Int>()
    private var position = 0L
    private var finished = false

    /** The font of the text layer, written with the first page that has text. */
    private var font: Int? = null

    /** The font of retyped words: its number, reserved with the first retyped page, and its glyphs. */
    private var visibleFont: Int? = null
    private val glyphs = sortedMapOf<Int, Char>()

    init {
        write("%PDF-1.7\n")
        // Marks the file as binary for transfer tools.
        write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))
    }

    /**
     * Adds a page of [widthMm] x [heightMm] that the JPEG fills completely. The bytes are stored
     * as they are; [imageWidth] and [imageHeight] must be the size of the colour JPEG. The words
     * of [text] are placed invisibly over their boxes, so that they can be searched and copied.
     * With [set] the page is retyped: it holds the whole text, and [text] is not used.
     */
    fun addPage(
        jpeg: ByteArray,
        imageWidth: Int,
        imageHeight: Int,
        widthMm: Double,
        heightMm: Double,
        text: PageText = PageText(),
        set: SetPage? = null,
    ) {
        check(!finished) { "The file is already finished" }
        require(imageWidth > 0 && imageHeight > 0 && widthMm > 0 && heightMm > 0) { "Empty page" }
        val width = points(widthMm)
        val height = points(heightMm)
        val layer = textLayer(text, set, width, height)
        val image = offsets.size + 1
        val content = image + 1
        val page = content + 1
        repeat(OBJECTS_PER_PAGE) { offsets.add(0L) }

        stream(
            image,
            "/Type /XObject /Subtype /Image /Width $imageWidth /Height $imageHeight " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
            jpeg,
        )
        val draw = "q ${number(width)} 0 0 ${number(height)} 0 0 cm /Im0 Do Q"
        val operators = if (layer.operators.isEmpty()) draw else "$draw\n${layer.operators}"
        stream(content, "", operators.toByteArray(Charsets.US_ASCII))
        obj(
            page,
            "<< /Type /Page /Parent $PAGE_TREE 0 R /MediaBox [0 0 ${number(width)} ${number(height)}] " +
                "/Resources << /XObject << /Im0 $image 0 R >>${layer.fonts} >> /Contents $content 0 R >>",
        )
        pages.add(page)
    }

    /** The operators of the text of a page, and the entry of its fonts in the resources. */
    private class Layer(
        val operators: String,
        val fonts: String,
    )

    /** Writes the fonts that the page needs and that are not there yet. */
    private fun textLayer(
        text: PageText,
        set: SetPage?,
        width: Double,
        height: Double,
    ): Layer {
        val retyped = set?.let { setOperators(it, width, height, TrueTypeFont.visible) }
        val words = retyped?.operators ?: textOperators(text, width, height)
        val invisible = retyped?.invisible ?: words.isNotEmpty()
        val named =
            listOfNotNull(
                invisible.takeIf { it }?.let { "/$FONT_NAME ${font ?: writeFont()} 0 R" },
                retyped?.glyphs?.takeIf { it.isNotEmpty() }?.let { "/$VISIBLE_FONT_NAME ${visibleFont(it)} 0 R" },
            )
        return Layer(words, if (named.isEmpty()) "" else " /Font << ${named.joinToString(" ")} >>")
    }

    /** Notes the glyphs for the font of retyped words and returns its number. */
    private fun visibleFont(used: Map<Int, Char>): Int {
        used.forEach { (glyph, char) -> glyphs.putIfAbsent(glyph, char) }
        return visibleFont ?: reserve(VISIBLE_FONT_OBJECTS).also { visibleFont = it }
    }

    /** Writes the objects of the font, once per file, and returns the number of the font. */
    private fun writeFont(): Int {
        val type0 = offsets.size + 1
        val cidFont = type0 + 1
        val descriptor = cidFont + 1
        val file = descriptor + 1
        val glyphs = file + 1
        val unicode = glyphs + 1
        repeat(FONT_OBJECTS) { offsets.add(0L) }

        obj(
            type0,
            "<< /Type /Font /Subtype /Type0 /BaseFont /GlyphLessFont /Encoding /Identity-H " +
                "/DescendantFonts [$cidFont 0 R] /ToUnicode $unicode 0 R >>",
        )
        obj(
            cidFont,
            "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /GlyphLessFont " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
                "/FontDescriptor $descriptor 0 R /DW $GLYPH_WIDTH /CIDToGIDMap $glyphs 0 R >>",
        )
        obj(
            descriptor,
            "<< /Type /FontDescriptor /FontName /GlyphLessFont /Flags 5 /FontBBox [0 0 $GLYPH_WIDTH 1000] " +
                "/ItalicAngle 0 /Ascent 1000 /Descent -1 /CapHeight 1000 /StemV 80 /FontFile2 $file 0 R >>",
        )
        val program = glyphlessFont()
        stream(file, "/Length1 ${program.size}", program)
        stream(glyphs, "/Filter /FlateDecode", cidToGidMap())
        stream(unicode, "", toUnicodeMap().toByteArray(Charsets.US_ASCII))
        font = type0
        return type0
    }

    /** Keeps the numbers of [count] objects that are written later and returns the first one. */
    private fun reserve(count: Int): Int {
        val first = offsets.size + 1
        repeat(count) { offsets.add(0L) }
        return first
    }

    /** Written at the end, when all used glyphs are known. */
    private fun writeVisibleFont(first: Int) {
        visibleFontObjects(first, glyphs, TrueTypeFont.visible).forEachIndexed { index, part ->
            val data = part.data
            if (data == null) obj(first + index, part.body) else stream(first + index, part.body, data)
        }
    }

    /** Writes the page tree and the cross-reference table. A file needs at least one page. */
    fun finish() {
        check(!finished) { "The file is already finished" }
        check(pages.isNotEmpty()) { "No pages" }
        finished = true
        visibleFont?.let(::writeVisibleFont)
        obj(CATALOG, "<< /Type /Catalog /Pages $PAGE_TREE 0 R >>")
        val kids = pages.joinToString(" ") { "$it 0 R" }
        obj(PAGE_TREE, "<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")

        val table = position
        val size = offsets.size + 1
        write("xref\n0 $size\n0000000000 65535 f \n")
        offsets.forEach { write("${it.toString().padStart(10, '0')} 00000 n \n") }
        write("trailer\n<< /Size $size /Root $CATALOG 0 R >>\nstartxref\n$table\n%%EOF\n")
        output.flush()
    }

    private fun points(mm: Double): Double = mm / MM_PER_INCH * POINTS_PER_INCH

    private fun obj(
        number: Int,
        body: String,
    ) {
        offsets[number - 1] = position
        write("$number 0 obj\n$body\nendobj\n")
    }

    private fun stream(
        number: Int,
        entries: String,
        data: ByteArray,
    ) {
        offsets[number - 1] = position
        write("$number 0 obj\n<< $entries /Length ${data.size} >>\nstream\n")
        write(data)
        write("\nendstream\nendobj\n")
    }

    private fun write(text: String) = write(text.toByteArray(Charsets.US_ASCII))

    private fun write(bytes: ByteArray) {
        output.write(bytes)
        position += bytes.size
    }
}
