package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val PHOTO_WIDTH = 2000
private const val PHOTO_HEIGHT = 2600

/** Pixels per millimetre of the flat page that is painted into the photo. */
private const val PAGE_SCALE = 6f
private const val WIDTH_MM = 210
private const val HEIGHT_MM = 297

/** The dark square on the page: left, top and side. */
private const val SQUARE_LEFT = 40
private const val SQUARE_TOP = 60
private const val SQUARE_SIDE = 80

/** Corners of the tilted page in the photo, clockwise from the top left. */
private val CORNERS = floatArrayOf(330f, 260f, 1720f, 370f, 1850f, 2380f, 170f, 2290f)

@RunWith(AndroidJUnit4::class)
class PageRendererTest {
    private val renderer = PageRenderer()

    private val page =
        Page(
            photo = "unused",
            outline =
                CORNERS
                    .toList()
                    .chunked(2)
                    .map { (x, y) -> point(x, y) }
                    .let { (a, b, c, d) -> Quad(a, b, c, d) },
        )

    private fun point(
        x: Float,
        y: Float,
    ) = Point(x.toDouble() / PHOTO_WIDTH, y.toDouble() / PHOTO_HEIGHT)

    /** A warm page that gets darker to the right, with a dark square, seen at an angle on a dark table. */
    private fun photo(): Bitmap {
        val width = WIDTH_MM * PAGE_SCALE
        val height = HEIGHT_MM * PAGE_SCALE
        val flat = createBitmap(width.toInt(), height.toInt())
        val paint = Paint()
        paint.shader =
            LinearGradient(0f, 0f, width, 0f, Color.rgb(217, 189, 153), Color.rgb(152, 132, 107), Shader.TileMode.CLAMP)
        Canvas(flat).drawRect(0f, 0f, width, height, paint)
        paint.shader = null
        paint.color = Color.rgb(30, 25, 20)
        Canvas(flat).drawRect(
            SQUARE_LEFT * PAGE_SCALE,
            SQUARE_TOP * PAGE_SCALE,
            (SQUARE_LEFT + SQUARE_SIDE) * PAGE_SCALE,
            (SQUARE_TOP + SQUARE_SIDE) * PAGE_SCALE,
            paint,
        )

        val result = createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT)
        val canvas = Canvas(result)
        canvas.drawColor(Color.rgb(50, 45, 40))
        val matrix = Matrix()
        val source = floatArrayOf(0f, 0f, width, 0f, width, height, 0f, height)
        assertTrue(matrix.setPolyToPoly(source, 0, CORNERS, 0, 4))
        canvas.drawBitmap(flat, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return result
    }

    private fun render(
        file: File,
        page: Page = this.page,
        maxEdge: Int? = null,
    ) = runBlocking { renderer.render(file, page, PageFormat.A4, maxEdge) }

    private fun Bitmap.at(
        xMm: Double,
        yMm: Double,
    ): Int = getPixel((xMm / WIDTH_MM * width).toInt(), (yMm / HEIGHT_MM * height).toInt())

    private fun luma(colour: Int) = (Color.red(colour) + Color.green(colour) + Color.blue(colour)) / 3

    @Test
    fun straightensATiltedWarmPage() {
        val result = render(TestPhotos.writeJpeg(photo(), "tilted.jpg"))
        val bitmap = result.bitmap

        assertEquals(WIDTH_MM.toDouble(), result.size.widthMm, 0.0)
        assertEquals(HEIGHT_MM.toDouble(), result.size.heightMm, 0.0)
        assertEquals(result.size.widthPx, bitmap.width)
        assertEquals(result.size.heightPx, bitmap.height)
        assertEquals(HEIGHT_MM.toDouble() / WIDTH_MM, bitmap.height.toDouble() / bitmap.width, 0.002)

        // The square is where it was painted, so the proportions are right.
        val right = SQUARE_LEFT + SQUARE_SIDE
        val bottom = SQUARE_TOP + SQUARE_SIDE
        val middleX = SQUARE_LEFT + SQUARE_SIDE / 2.0
        val middleY = SQUARE_TOP + SQUARE_SIDE / 2.0
        listOf(
            SQUARE_LEFT + 1.5 to middleY,
            right - 1.5 to middleY,
            middleX to SQUARE_TOP + 1.5,
            middleX to bottom - 1.5,
        ).forEach { (x, y) -> assertTrue("inside at $x, $y", luma(bitmap.at(x, y)) < 90) }
        listOf(
            SQUARE_LEFT - 1.5 to middleY,
            right + 1.5 to middleY,
            middleX to SQUARE_TOP - 1.5,
            middleX to bottom + 1.5,
        ).forEach { (x, y) -> assertTrue("outside at $x, $y", luma(bitmap.at(x, y)) > 200) }

        assertNotNull(result.paper)
        assertTrue(result.paper?.model == CorrectionModel.CURVED || result.paper?.model == CorrectionModel.PLANE)
        listOf(10.0 to 10.0, 200.0 to 10.0, 105.0 to 220.0, 10.0 to 285.0, 200.0 to 285.0).forEach { (x, y) ->
            val colour = bitmap.at(x, y)
            val channels = intArrayOf(Color.red(colour), Color.green(colour), Color.blue(colour))
            var low = 255
            var high = 0
            channels.forEach {
                low = min(low, it)
                high = max(high, it)
            }
            assertTrue("neutral at $x, $y: ${channels.toList()}", high - low <= 5)
            assertTrue("bright at $x, $y: ${channels.toList()}", abs(high - 247) <= 8)
        }
    }

    @Test
    fun cornersSlightlyOutsideThePageShowNoTable() {
        // Each corner lies 0.3% of the page size outside the page.
        val centreX = CORNERS.filterIndexed { index, _ -> index % 2 == 0 }.average().toFloat()
        val centreY = CORNERS.filterIndexed { index, _ -> index % 2 == 1 }.average().toFloat()
        val (a, b, c, d) =
            page.outline.corners.map {
                val x = centreX / PHOTO_WIDTH
                val y = centreY / PHOTO_HEIGHT
                Point(x + (it.x - x) * 1.006, y + (it.y - y) * 1.006)
            }
        val loose = page.copy(outline = Quad(a, b, c, d), correction = false)

        val bitmap = render(TestPhotos.writeJpeg(photo(), "loose.jpg"), loose).bitmap

        for (x in 0 until bitmap.width) {
            assertTrue("top at $x", luma(bitmap.getPixel(x, 0)) > 100)
            assertTrue("bottom at $x", luma(bitmap.getPixel(x, bitmap.height - 1)) > 100)
        }
        for (y in 0 until bitmap.height) {
            assertTrue("left at $y", luma(bitmap.getPixel(0, y)) > 100)
            assertTrue("right at $y", luma(bitmap.getPixel(bitmap.width - 1, y)) > 100)
        }
    }

    @Test
    fun transparentPartsOfAPngAreWhite() {
        val file = TestPhotos.file("transparent.png")
        file.outputStream().use {
            assertTrue(createBitmap(600, 800).compress(Bitmap.CompressFormat.PNG, 100, it))
        }

        val bitmap = render(file, page.copy(correction = false)).bitmap

        assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
    }

    @Test
    fun previewAndExportUseTheSameCorrection() {
        val file = TestPhotos.writeJpeg(photo(), "same.jpg")
        val full = render(file)
        val preview = render(file, maxEdge = 600)

        assertEquals(600, preview.bitmap.height)
        assertEquals(full.size, preview.size)
        assertEquals(full.paper?.model, preview.paper?.model)
        for (u in listOf(0.0, 0.3, 0.7, 1.0)) {
            for (v in listOf(0.0, 0.5, 1.0)) {
                for (channel in 0..2) {
                    val expected = checkNotNull(full.paper).valueAt(u, v, channel)
                    assertEquals(expected, checkNotNull(preview.paper).valueAt(u, v, channel), 0.0)
                }
            }
        }
    }

    @Test
    fun correctionOffKeepsTheColours() {
        val result = render(TestPhotos.writeJpeg(photo(), "off.jpg"), page.copy(correction = false))

        assertNull(result.paper)
        TestPhotos.assertColour("paper", Color.rgb(214, 187, 151), result.bitmap.at(10.0, 10.0), tolerance = 8)
    }

    @Test
    fun jpegCarriesNoMetadata() {
        val file =
            TestPhotos.writeJpeg(photo(), "gps.jpg", ExifInterface.ORIENTATION_NORMAL, gps = true)
        assertNotNull(ExifInterface(file).latLong)

        val jpeg = encodeJpeg(render(file).bitmap)

        val output = TestPhotos.file("output.jpg").apply { writeBytes(jpeg) }
        assertNull(ExifInterface(output).latLong)
        assertTrue("EXIF block found", !String(jpeg, Charsets.ISO_8859_1).contains("Exif\u0000\u0000"))
    }
}
