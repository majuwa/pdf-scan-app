package de.majuwa.android.pdfscan.render

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecognitionTest {
    private fun page(): Bitmap {
        val bitmap = createBitmap(1200, 1700)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 72f
            }
        canvas.drawText("Größe über alles", 120f, 300f, paint)
        canvas.drawText("Scanning works offline", 120f, 500f, paint)
        return bitmap
    }

    @Test
    fun theWordsOfARenderedPageAreReadAtTheirPlace() {
        val photo = TestPhotos.writeJpeg(page(), "words.jpg")
        val engine = MlKitOcrEngine()

        val encoded = runBlocking { PageRenderer().encode(photo, Page(photo.name), PageFormat.A4, engine) }

        val words = encoded.text.lines.flatMap { it.words }
        val text = words.joinToString(" ") { it.text }
        listOf("Größe", "über", "alles", "Scanning", "offline").forEach { assertTrue(text, it in text) }
        val first = words.first { it.text == "Scanning" }.box
        assertTrue(first.toString(), first.left in 0.05..0.15 && first.top in 0.2..0.3)
    }

    @Test
    fun theExportedFileHoldsTheWords() {
        val photo = TestPhotos.writeJpeg(page(), "searchable.jpg")
        val renderer = PageRenderer()
        val engine = MlKitOcrEngine()
        val exporter =
            PdfExporter(photo.parentFile ?: error("no folder"), { page, format, withText ->
                renderer.encode(TestPhotos.file(page.photo), page, format, engine, withText)
            })
        val output = TestPhotos.file("searchable.pdf")
        output.delete()

        runBlocking { exporter.export(Draft(pages = listOf(Page(photo.name))), FileTarget(output)) { _, _ -> } }

        PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            val text = pdf.openPage(0).use { page -> page.textContents.joinToString(" ") { it.text } }
            listOf("Größe", "über", "alles").forEach { assertTrue(text, it in text) }
        }
    }

    @Test
    fun theInstalledAppAsksForTheCameraAndTheInternetOnlyAndHasNoUsageReporting() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val flags =
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
        val info =
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )

        val permissions = info.requestedPermissions.orEmpty().filter { it.startsWith("android.permission.") }
        assertEquals(listOf("android.permission.CAMERA", "android.permission.INTERNET"), permissions.sorted())
        val components = info.services.orEmpty().map { it.name } + info.receivers.orEmpty().map { it.name }
        assertEquals(emptyList<String>(), components.filter { "datatransport" in it })
    }
}
