package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val WIDTH = 1240
private const val HEIGHT = 1754
private const val X = 620
private const val Y = 1200
private const val CORE = 10.0

// Soft enough for the fill at full size: a steeper spot differs too much from block to block.
private const val EDGE = 150.0
private val FORMAT = PageFormat.A4

/** A drawn tinted page with a glare spot goes through recognition, the fill and the encoder. */
@RunWith(AndroidJUnit4::class)
class FillDeviceTest {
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
        val bitmap = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(175, 195, 220))
        for (y in Y - EDGE.toInt()..Y + EDGE.toInt()) {
            for (x in X - EDGE.toInt()..X + EDGE.toInt()) {
                val t = ((EDGE - hypot((x - X).toDouble(), (y - Y).toDouble())) / (EDGE - CORE)).coerceIn(0.0, 1.0)
                bitmap.setPixel(x, y, lightened(t * t * (3 - 2 * t)))
            }
        }
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(20, 20, 20)
                textSize = 46f
            }
        listOf("Die Vögel ziehen über das Land", "Große Schwärme rasten im Herbst")
            .forEachIndexed { index, line -> canvas.drawText(line, 160f, 260f + index * 90, paint) }
        return TestPhotos.writeJpeg(bitmap, "fill.jpg").name
    }

    private fun lightened(weight: Double): Int {
        fun mix(value: Int) = (value + (255 - value) * weight).roundToInt()
        return Color.rgb(mix(175), mix(195), mix(220))
    }

    /** The red value at the middle of the spot in the picture of an encoded page. */
    private fun middle(page: EncodedPage): Int {
        val bitmap: Bitmap = BitmapFactory.decodeByteArray(page.jpeg, 0, page.jpeg.size)
        return Color.red(bitmap.getPixel(bitmap.width * X / WIDTH, bitmap.height * Y / HEIGHT))
    }

    @Test
    fun theSpotIsFilledInTheExportAndStaysWithoutTheSwitch() {
        // Correction would take the tint for the paper and hide the spot.
        val page = Page(photo(), correction = false)
        val filled = page.copy(fillBackground = true)

        assertNull(runBlocking { finisher.encode(page, FORMAT) })
        assertTrue(middle(runBlocking { renderer.encode(TestPhotos.file(page.photo), page, FORMAT) }) > 240)
        assertEquals(1, runBlocking { finisher.finish(filled, FORMAT) }.filled)
        assertTrue(middle(checkNotNull(runBlocking { finisher.encode(filled, FORMAT) })) < 190)
    }
}
