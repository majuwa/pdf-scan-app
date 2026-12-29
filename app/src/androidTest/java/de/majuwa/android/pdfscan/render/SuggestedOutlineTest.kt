package de.majuwa.android.pdfscan.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.edgeMiddle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val WIDTH = 1200
private const val HEIGHT = 1600

@RunWith(AndroidJUnit4::class)
class SuggestedOutlineTest {
    /** A bent light page on a dark table, stored turned as a camera does. */
    @Test
    fun aBentPageIsFoundAndFlattened() {
        val bitmap = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(60, 45, 35))
        // A quadratic curve reaches half of its control point's distance.
        val page =
            Path().apply {
                moveTo(120f, 300f)
                quadTo(600f, 140f, 1080f, 300f)
                lineTo(1080f, 1400f)
                quadTo(600f, 1240f, 120f, 1400f)
                close()
            }
        canvas.drawPath(page, Paint().apply { color = Color.rgb(225, 220, 205) })
        // A line one third down the page that bends as the edges do, kept off the sides.
        val line =
            Path().apply {
                for (step in 5..95) {
                    val across = step / 100f
                    val x = 120f + 960f * across
                    val y = 300f + 1100f / 3 - 320f * across * (1 - across)
                    if (step == 5) moveTo(x, y) else lineTo(x, y)
                }
            }
        val pen =
            Paint().apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 14f
            }
        canvas.drawPath(line, pen)
        val photo = TestPhotos.writeJpeg(bitmap, "bent.jpg", ExifInterface.ORIENTATION_ROTATE_90)
        val renderer = PageRenderer()

        val outline = checkNotNull(runBlocking { renderer.suggestOutline(photo) })

        assertEquals(220.0 / HEIGHT, outline.edgeMiddle(0).y, 0.008)
        assertEquals(1320.0 / HEIGHT, outline.edgeMiddle(2).y, 0.008)
        val rendered =
            runBlocking { renderer.render(photo, Page(photo.name, outline, correction = false), PageFormat.A4) }
        val result = rendered.bitmap
        for (x in listOf(0, result.width / 2, result.width - 1)) {
            for (y in listOf(0, result.height - 1)) {
                assertTrue("table at $x, $y", Color.red(result.getPixel(x, y)) > 180)
            }
        }
        val rows =
            listOf(0.1, 0.3, 0.5, 0.7, 0.9).map { share ->
                val x = (share * result.width).toInt()
                (result.height / 5 until result.height / 2)
                    .filter { Color.red(result.getPixel(x, it)) < 128 }
                    .average() / result.height
            }
        assertTrue("the line is at $rows", rows.max() - rows.min() < 0.01)
        assertEquals(1.0 / 3, rows[2], 0.01)
    }
}
