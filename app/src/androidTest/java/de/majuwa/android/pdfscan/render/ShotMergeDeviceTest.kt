package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.Shot
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

private const val WIDTH = 1800
private const val HEIGHT = 2400

private const val LEFT = 180f
private const val TOP = 192f
private const val RIGHT = 1620f
private const val BOTTOM = 2208f

@RunWith(AndroidJUnit4::class)
class ShotMergeDeviceTest {
    private val renderer = PageRenderer()

    private val outline =
        Quad(
            Point(LEFT.toDouble() / WIDTH, TOP.toDouble() / HEIGHT),
            Point(RIGHT.toDouble() / WIDTH, TOP.toDouble() / HEIGHT),
            Point(RIGHT.toDouble() / WIDTH, BOTTOM.toDouble() / HEIGHT),
            Point(LEFT.toDouble() / WIDTH, BOTTOM.toDouble() / HEIGHT),
        )

    /** A page of words on a dark table, shifted by [shift] pixels, with a glare spot at [spot]. */
    private fun photo(
        spot: Point? = null,
        shift: Float = 0f,
    ): Bitmap {
        val bitmap = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(50, 45, 40))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.translate(shift, shift)
        paint.color = Color.rgb(200, 200, 200)
        canvas.drawRect(LEFT, TOP, RIGHT, BOTTOM, paint)
        paint.color = Color.rgb(35, 35, 35)
        val random = Random(7)
        var y = TOP + 100
        while (y < BOTTOM - 120) {
            var x = LEFT + 100
            while (x < RIGHT - 200) {
                repeat(random.nextInt(2, 9)) {
                    repeat(3) {
                        val dx = random.nextInt(0, 10)
                        val dy = random.nextInt(0, 16)
                        val upright = random.nextBoolean()
                        canvas.drawRect(
                            x + dx,
                            y + dy,
                            x + dx + if (upright) 4 else 11,
                            y + dy + if (upright) 10 else 4,
                            paint,
                        )
                    }
                    x += 17
                }
                x += 22
            }
            y += 40
        }
        if (spot != null) {
            val centreX = LEFT + (RIGHT - LEFT) * spot.x.toFloat()
            val centreY = TOP + (BOTTOM - TOP) * spot.y.toFloat()
            paint.shader =
                RadialGradient(
                    centreX,
                    centreY,
                    200f,
                    intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.7f, 1f),
                    Shader.TileMode.CLAMP,
                )
            canvas.drawCircle(centreX, centreY, 200f, paint)
        }
        return bitmap
    }

    private fun file(
        name: String,
        spot: Point? = null,
        shift: Float = 0f,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
    ): File = TestPhotos.writeJpeg(photo(spot, shift), name, orientation)

    private fun page(
        vararg shots: String,
        photo: String = "merge-first.jpg",
    ) = Page(photo, outline, correction = false, shots = shots.map { Shot(it) })

    private fun render(
        file: File,
        page: Page,
        maxEdge: Int? = null,
    ) = runBlocking { renderer.render(file, page, PageFormat.A4, maxEdge) }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    /** The mean difference of the green channel around the glare spot of the first shot. */
    private fun difference(
        one: Bitmap,
        other: Bitmap,
    ): Double {
        var sum = 0.0
        var count = 0
        for (y in (one.height * 0.27).toInt() until (one.height * 0.33).toInt()) {
            for (x in (one.width * 0.26).toInt() until (one.width * 0.34).toInt()) {
                sum += abs(Color.green(one.getPixel(x, y)) - Color.green(other.getPixel(x, y)))
                count++
            }
        }
        return sum / count
    }

    private val firstSpot = Point(0.3, 0.3)
    private val otherSpot = Point(0.7, 0.7)

    @Test
    fun theMergedPageShowsThePrintUnderTheGlareAndDoesNotReportIt() {
        val first = file("merge-first.jpg", firstSpot)
        file("merge-second.jpg", otherSpot, shift = 25f)
        val clean = render(file("merge-clean.jpg"), page(photo = "merge-clean.jpg")).bitmap

        val glared = render(first, page())
        val merged = render(first, page("merge-second.jpg"))

        assertTrue(glared.glare.areas().isNotEmpty())
        assertEquals(1, merged.merge?.replacedAreas)
        assertTrue(merged.glare.areas().isEmpty())
        assertTrue(difference(clean, glared.bitmap) > 40)
        val left = difference(clean, merged.bitmap)
        assertTrue("difference $left", left < 20)
    }

    @Test
    fun aSecondShotStoredTurnedIsMerged() {
        val first = file("merge-first.jpg", firstSpot)
        file("merge-turned.jpg", otherSpot, orientation = ExifInterface.ORIENTATION_ROTATE_90)

        val merged = render(first, page("merge-turned.jpg"))

        assertEquals(1, merged.merge?.replacedAreas)
    }

    @Test
    fun anUnreadableShotLeavesThePageAsItIsWithOneShot() {
        val first = file("merge-first.jpg", firstSpot)

        val alone = render(first, page())
        val merged = render(first, page("merge-missing.jpg"))

        assertEquals(0, merged.merge?.replacedAreas)
        assertArrayEquals(alone.bitmap.pixels(), merged.bitmap.pixels())
    }

    @Test
    fun previewAndExportUseTheSameShots() {
        val first = file("merge-first.jpg", firstSpot)
        file("merge-second.jpg", otherSpot, shift = 25f)
        val page = page("merge-second.jpg")

        val export = render(first, page)
        val preview = PageRenderer().let { runBlocking { it.render(first, page, PageFormat.A4, 800) } }

        assertEquals(export.merge, preview.merge)
        assertEquals(export.glare.areas(), preview.glare.areas())
    }

    @Test
    fun aMergedPageRendersTheSameOnceItsPlanIsKept() {
        val first = file("merge-first.jpg", firstSpot)
        file("merge-second.jpg", otherSpot, shift = 25f)
        // Converging edges, so that the width in the middle asks for another sample size of the photo
        // than the longer edge does: with this photo and size 1 instead of 2.
        val converging =
            Quad(Point(0.067, 0.04), Point(0.933, 0.04), Point(0.861, 0.96), Point(0.139, 0.96))
        val page = page("merge-second.jpg").copy(outline = converging)

        val planned = render(first, page, 1024)
        val kept = render(first, page, 1024)

        assertArrayEquals(planned.bitmap.pixels(), kept.bitmap.pixels())
    }
}
