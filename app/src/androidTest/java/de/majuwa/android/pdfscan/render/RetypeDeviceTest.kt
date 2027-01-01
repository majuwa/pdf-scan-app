package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.retype
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.rebuild.RebuildResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DPI = 150
private const val TOLERANCE = 2
private val FORMAT = PageFormat.A4

/** A drawn German page goes through recognition, plan, PDF and the PDF renderer of the system. */
@RunWith(AndroidJUnit4::class)
class RetypeDeviceTest {
    private val renderer = PageRenderer()
    private val ocr = MlKitOcrEngine()
    private val finisher =
        PageFinisher(
            renderer,
            ocr,
            TestPhotos::file,
            reading = { page, format -> renderer.read(TestPhotos.file(page.photo), page, format, ocr) },
            corrected = { _, _ -> null },
        )

    private fun photo(): String {
        val bitmap = createBitmap(1240, 1754)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(235, 235, 232))
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(20, 20, 20)
                textSize = 46f
            }
        val lines = listOf("Die Vögel ziehen über das Land", "Große Schwärme rasten im Herbst", "Dann wird es still")
        lines.forEachIndexed { index, line -> canvas.drawText(line, 160f, 260f + index * 90, paint) }
        return TestPhotos.writeJpeg(bitmap, "retype.jpg").name
    }

    @Test
    fun theExportShowsTheRetypedWordsWhereThePreviewDrawsThem() {
        val page = Page(photo()).retype(true, FORMAT)

        val finished = runBlocking { finisher.finish(page, FORMAT) }
        val result = finished.result
        assertTrue("$result", result is RebuildResult.Retyped && result.retyped >= 8)
        val set = (result as RebuildResult.Retyped).set

        val exporter =
            PdfExporter(
                TestPhotos.file(page.photo).parentFile ?: error("no folder"),
                { each, format, _ -> renderer.encode(TestPhotos.file(each.photo), each, format) },
                finish = finisher::encode,
            )
        val output = TestPhotos.file("retyped.pdf")
        output.delete()
        runBlocking { exporter.export(Draft(listOf(page), FORMAT), FileTarget(output)) { _, _ -> } }

        val width = (finished.rendered.size.widthMm / 25.4 * DPI).roundToInt()
        val height = (finished.rendered.size.heightMm / 25.4 * DPI).roundToInt()
        val preview = finished.rendered.bitmap
        drawRetyped(preview, set)
        val shown = Bitmap.createScaledBitmap(preview, width, height, true)
        val exported = createBitmap(width, height).apply { eraseColor(Color.WHITE) }
        PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            pdf.openPage(0).use { it.render(exported, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }

        set.lines.flatMap { it.words }.filter { it.face != null }.forEach { word ->
            val box = word.word.box
            val area =
                Rect(
                    (box.left * width).toInt() - 4,
                    (box.top * height).toInt() - 4,
                    (box.right * width).toInt() + 4,
                    (box.bottom * height).toInt() + 4,
                )
            val expected = ink(shown, area)
            val actual = ink(exported, area)
            listOf(
                expected.left to actual.left,
                expected.top to actual.top,
                expected.right to actual.right,
                expected.bottom to actual.bottom,
            ).forEach { (one, other) ->
                assertTrue("${word.word.text}: $expected $actual", abs(one - other) <= TOLERANCE)
            }
        }
        assertEquals(
            1,
            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use {
                it.pageCount
            },
        )
    }

    /** The bounding box of the dark pixels in [area]. */
    private fun ink(
        bitmap: Bitmap,
        area: Rect,
    ): Rect {
        val found = Rect(area.right, area.bottom, area.left, area.top)
        for (y in maxOf(0, area.top) until minOf(bitmap.height, area.bottom)) {
            for (x in maxOf(0, area.left) until minOf(bitmap.width, area.right)) {
                if (Color.green(bitmap.getPixel(x, y)) >= 128) continue
                found.left = minOf(found.left, x)
                found.top = minOf(found.top, y)
                found.right = maxOf(found.right, x + 1)
                found.bottom = maxOf(found.bottom, y + 1)
            }
        }
        return found
    }
}
