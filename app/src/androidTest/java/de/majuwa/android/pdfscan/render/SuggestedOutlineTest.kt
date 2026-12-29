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
                moveTo(200f, 300f)
                quadTo(600f, 140f, 1000f, 300f)
                lineTo(1000f, 1300f)
                quadTo(600f, 1140f, 200f, 1300f)
                close()
            }
        canvas.drawPath(page, Paint().apply { color = Color.rgb(225, 220, 205) })
        val photo = TestPhotos.writeJpeg(bitmap, "bent.jpg", ExifInterface.ORIENTATION_ROTATE_90)
        val renderer = PageRenderer()

        val outline = checkNotNull(runBlocking { renderer.suggestOutline(photo) })

        assertEquals(220.0 / HEIGHT, outline.edgeMiddle(0).y, 0.008)
        assertEquals(1220.0 / HEIGHT, outline.edgeMiddle(2).y, 0.008)
        val rendered =
            runBlocking { renderer.render(photo, Page(photo.name, outline, correction = false), PageFormat.A4) }
        val result = rendered.bitmap
        for (x in listOf(0, result.width / 2, result.width - 1)) {
            for (y in listOf(0, result.height - 1)) {
                assertTrue("table at $x, $y", Color.red(result.getPixel(x, y)) > 180)
            }
        }
    }
}
