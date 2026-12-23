package de.majuwa.android.pdfscan.pdf

import java.io.OutputStream
import java.util.Locale

private const val CATALOG = 1
private const val PAGE_TREE = 2
private const val OBJECTS_PER_PAGE = 3
private const val POINTS_PER_INCH = 72.0
private const val MM_PER_INCH = 25.4

/**
 * Writes a PDF with one JPEG per page straight to [output], keeping only the object offsets
 * in memory. The caller adds the pages, calls [finish] and closes the stream.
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

    init {
        write("%PDF-1.7\n")
        // Marks the file as binary for transfer tools.
        write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))
    }

    /**
     * Adds a page of [widthMm] x [heightMm] that the JPEG fills completely. The bytes are stored
     * as they are; [imageWidth] and [imageHeight] must be the size of the colour JPEG.
     */
    fun addPage(
        jpeg: ByteArray,
        imageWidth: Int,
        imageHeight: Int,
        widthMm: Double,
        heightMm: Double,
    ) {
        check(!finished) { "The file is already finished" }
        require(imageWidth > 0 && imageHeight > 0 && widthMm > 0 && heightMm > 0) { "Empty page" }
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
        val width = points(widthMm)
        val height = points(heightMm)
        stream(content, "", "q $width 0 0 $height 0 0 cm /Im0 Do Q".toByteArray(Charsets.US_ASCII))
        obj(
            page,
            "<< /Type /Page /Parent $PAGE_TREE 0 R /MediaBox [0 0 $width $height] " +
                "/Resources << /XObject << /Im0 $image 0 R >> >> /Contents $content 0 R >>",
        )
        pages.add(page)
    }

    /** Writes the page tree and the cross-reference table. A file needs at least one page. */
    fun finish() {
        check(!finished) { "The file is already finished" }
        check(pages.isNotEmpty()) { "No pages" }
        finished = true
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

    private fun points(mm: Double): String = String.format(Locale.ROOT, "%.4f", mm / MM_PER_INCH * POINTS_PER_INCH)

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
