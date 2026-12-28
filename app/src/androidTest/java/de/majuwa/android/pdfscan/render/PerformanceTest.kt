package de.majuwa.android.pdfscan.render

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import kotlin.time.measureTimedValue

private const val TAG = "PdfScanPerformance"
private const val PAPER_LEVEL = 0.97

/** The part of each side that a coloured corner of the generated page takes. */
private const val CORNER = 0.25f

/** The paper of the generated page, in warm light. */
private val PAPER = Color.rgb(217, 189, 153)

/**
 * Time and peak memory of one A4 page from a large photo, as the export renders it. The numbers
 * are reported, not judged: the limit of 5 s holds for a phone. `docs/architecture.md` says how
 * to read them.
 */
@RunWith(AndroidJUnit4::class)
class PerformanceTest {
    private val photos = mutableListOf<File>()

    @Test
    fun twelveMegapixelPhoto() {
        val file = writePage("12mp.jpg", 3000, 4000, ExifInterface.ORIENTATION_NORMAL)

        measure("12 MP", file)
    }

    @Test
    fun rotatedFiftyMegapixelPhoto() {
        // Stored on its side: 8160 x 6120 pixels that are shown as 6120 x 8160.
        val file = writePage("50mp.jpg", 6120, 8160, ExifInterface.ORIENTATION_ROTATE_90)

        measure("50 MP, rotated", file)
    }

    @Test
    fun noProcessExitForMemory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Exits of an earlier build say nothing about this one.
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val exits =
            context
                .getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 0)
                .filter { it.timestamp >= installed }
        val lowMemory = exits.filter { it.reason == ApplicationExitInfo.REASON_LOW_MEMORY }
        report("${exits.size} process exits since the install, for low memory: ${lowMemory.size}")
        lowMemory.forEach { report(it.toString()) }

        // Low memory of the whole device is only reported; the limiter is aimed at the app.
        assumeTrue("No memory limiter before Android 17", Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN)
        assumeTrue("No process exit since the install", exits.isNotEmpty())
        val limited = exits.filter { it.description.orEmpty().contains("MemoryLimiter") }
        assertTrue(limited.toString(), limited.isEmpty())
    }

    @After
    fun deletePhotos() {
        photos.forEach { it.delete() }
    }

    /**
     * Writes a photo of a page that is [width] x [height] pixels when upright: warm paper with
     * lines of dark marks and a colour in each corner. Only one bitmap of the photo exists.
     */
    private fun writePage(
        name: String,
        width: Int,
        height: Int,
        orientation: Int,
    ): File {
        val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90
        val stored = createBitmap(if (rotated) height else width, if (rotated) width else height, Bitmap.Config.RGB_565)
        val canvas = Canvas(stored)
        // Draws in upright coordinates into the pixels as the camera stores them.
        if (rotated) {
            canvas.translate(0f, width.toFloat())
            canvas.rotate(-90f)
        }
        draw(canvas, width.toFloat(), height.toFloat())
        val file = TestPhotos.file(name).also { photos += it }
        file.outputStream().use { assertTrue(stored.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        stored.recycle()
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return file
    }

    private fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
    ) {
        canvas.drawColor(PAPER)
        val paint = Paint()
        paint.color = Color.rgb(40, 35, 30)
        val step = width / 100
        for (line in 30..70) {
            for (mark in 10..89) {
                val x = mark * step
                val y = line * height / 100
                canvas.drawRect(x, y, x + step / 2, y + step / 4, paint)
            }
        }
        val colours = listOf(TestPhotos.RED, TestPhotos.GREEN, TestPhotos.BLUE, TestPhotos.YELLOW)
        colours.forEachIndexed { index, colour ->
            paint.color = colour
            val left = if (index % 2 == 0) 0f else width * (1 - CORNER)
            val top = if (index < 2) 0f else height * (1 - CORNER)
            canvas.drawRect(left, top, left + width * CORNER, top + height * CORNER, paint)
        }
    }

    private fun measure(
        name: String,
        photo: File,
    ) {
        val whole = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))
        val memory = PeakMemory()
        val (encoded, time) =
            measureTimedValue {
                val renderer = PageRenderer()
                runBlocking { renderer.render(photo, Page(photo.name, whole), PageFormat.A4) }
            }
        assertEquals(CorrectionModel.CURVED, encoded.paper?.model)
        val (jpeg, encodeTime) = measureTimedValue { runBlocking { encoded.encode() } }
        val used = memory.describe()
        report(
            "$name: ${(time + encodeTime).inWholeMilliseconds} ms " +
                "(render ${time.inWholeMilliseconds}, JPEG ${encodeTime.inWholeMilliseconds}), $used",
        )

        // A4 at 300 dpi.
        assertEquals(2480, jpeg.widthPx)
        assertEquals(3507, jpeg.heightPx)
        assertContent(name, jpeg.jpeg)
    }

    private fun assertContent(
        name: String,
        jpeg: ByteArray,
    ) {
        val page = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)

        fun at(
            u: Double,
            v: Double,
        ) = page.getPixel((u * page.width).toInt(), (v * page.height).toInt())

        /** The colour that the correction makes of [colour] next to [PAPER]. */
        fun corrected(colour: Int): Int {
            fun channel(
                value: Int,
                paper: Int,
            ) = (value * PAPER_LEVEL * 255 / paper).toInt().coerceAtMost(255)
            return Color.rgb(
                channel(Color.red(colour), Color.red(PAPER)),
                channel(Color.green(colour), Color.green(PAPER)),
                channel(Color.blue(colour), Color.blue(PAPER)),
            )
        }
        TestPhotos.assertColour("$name paper", corrected(PAPER), at(0.5, 0.15))
        TestPhotos.assertColour("$name top left", corrected(TestPhotos.RED), at(0.1, 0.1))
        TestPhotos.assertColour("$name top right", corrected(TestPhotos.GREEN), at(0.9, 0.1))
        TestPhotos.assertColour("$name bottom left", corrected(TestPhotos.BLUE), at(0.1, 0.9))
        TestPhotos.assertColour("$name bottom right", corrected(TestPhotos.YELLOW), at(0.9, 0.9))
        page.recycle()
    }

    /** Into the output of `am instrument` and into logcat. */
    private fun report(line: String) {
        Log.i(TAG, line)
        InstrumentationRegistry
            .getInstrumentation()
            .sendStatus(0, Bundle().apply { putString("stream", "\n$line") })
    }
}

/**
 * The largest resident memory of this process from now on. It contains native memory and so the
 * pixels of bitmaps. The kernel keeps the value, so that short peaks are not missed.
 */
private class PeakMemory {
    /** The size at the start, or null when the kernel does not let the process reset its peak. */
    private val startKb: Long?

    init {
        Runtime.getRuntime().gc()
        startKb =
            try {
                // Resets the peak to the present size.
                File("/proc/self/clear_refs").writeText("5")
                read("VmRSS")
            } catch (e: IOException) {
                Log.w(TAG, "The peak memory cannot be reset", e)
                null
            }
    }

    fun describe(): String {
        val start = startKb ?: return "peak memory unknown"
        val peak = read("VmHWM")
        return "peak memory ${peak / 1024} MB, ${(peak - start) / 1024} MB above the start"
    }

    private fun read(key: String): Long =
        File("/proc/self/status")
            .useLines { lines -> lines.first { it.startsWith("$key:") } }
            .filter { it.isDigit() }
            .toLong()
}
