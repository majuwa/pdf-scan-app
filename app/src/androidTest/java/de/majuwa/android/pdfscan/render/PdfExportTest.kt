package de.majuwa.android.pdfscan.render

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.OutputStream

internal class FileTarget(
    private val file: File,
) : ExportTarget {
    var deleted = false

    override fun isEmpty(): Boolean = file.length() == 0L

    override fun open(): OutputStream = file.outputStream()

    override fun delete() {
        deleted = true
        file.delete()
    }
}

@RunWith(AndroidJUnit4::class)
class PdfExportTest {
    @Test
    fun theExportedFileOpensWithAllPagesInTheirSize() {
        val portrait = TestPhotos.writeJpeg(TestPhotos.quarters(1200, 1700), "portrait.jpg")
        val landscape = TestPhotos.writeJpeg(TestPhotos.quarters(1700, 1200), "landscape.jpg")
        val renderer = PageRenderer()
        val exporter =
            PdfExporter(portrait.parentFile ?: error("no folder"), { page, format, _ ->
                renderer.encode(TestPhotos.file(page.photo), page, format)
            })
        val output = TestPhotos.file("result.pdf")
        output.delete()
        val target = FileTarget(output)
        val pages = listOf(Page(portrait.name), Page(landscape.name), Page(portrait.name, quarterTurns = 1))

        runBlocking { exporter.export(Draft(pages = pages, format = PageFormat.A4), target) { _, _ -> } }

        assertFalse(target.deleted)
        PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            val sizes = List(pdf.pageCount) { index -> pdf.openPage(index).use { it.width to it.height } }
            // A4 is 595.28 x 841.89 points.
            assertEquals(listOf(595 to 841, 841 to 595, 841 to 595), sizes)
        }
    }
}
