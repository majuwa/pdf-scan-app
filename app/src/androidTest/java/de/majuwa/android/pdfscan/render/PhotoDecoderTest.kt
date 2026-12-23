package de.majuwa.android.pdfscan.render

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.imaging.Homography
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhotoDecoderTest {
    /** Off centre, so that a wrong mapping of the decoded region shows. */
    private val outline = Quad(Point(0.1, 0.2), Point(0.9, 0.2), Point(0.9, 0.9), Point(0.1, 0.9))

    @Test
    fun jpegInEveryOrientation() {
        val upright = TestPhotos.quarters()
        for (orientation in 1..8) {
            val file = TestPhotos.writeJpeg(upright, "orientation$orientation.jpg", orientation)

            assertUprightQuarters("orientation $orientation", file)
        }
    }

    @Test
    fun rotatedHeic() {
        // Made with sips from a JPEG with stored rotation: stored 400 x 600, shown 600 x 400.
        val file = TestPhotos.file("rotated.heic")
        InstrumentationRegistry.getInstrumentation().context.assets.open("rotated.heic").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }

        assertUprightQuarters("HEIC", file)
    }

    @Test
    fun emptyFile() {
        val file = TestPhotos.file("empty.jpg").apply { writeBytes(ByteArray(0)) }

        assertThrows(UnreadablePhotoException::class.java) { PhotoDecoder.read(file) }
    }

    @Test
    fun brokenFile() {
        val file = TestPhotos.file("broken.jpg").apply { writeText("this is not an image".repeat(100)) }

        assertThrows(UnreadablePhotoException::class.java) { PhotoDecoder.read(file) }
    }

    private fun assertUprightQuarters(
        name: String,
        file: File,
    ) {
        val photo = PhotoDecoder.read(file)
        assertEquals("$name width", 600, photo.uprightWidth)
        assertEquals("$name height", 400, photo.uprightHeight)

        for (sample in listOf(1, 2)) {
            val bounds = storedRegion(outline, photo.orientation, photo.storedWidth, photo.storedHeight)
            val region = bounds.aligned(sample, photo.storedWidth, photo.storedHeight)
            val bitmap = PhotoDecoder.decode(photo, region, sample)
            val map =
                RegionMap(Homography(outline), photo.orientation, photo.storedWidth, photo.storedHeight, region)

            fun colourAt(
                u: Double,
                v: Double,
            ): Int {
                val out = DoubleArray(2)
                map.map(u, v, out)
                return bitmap.getPixel((out[0] * bitmap.width).toInt(), (out[1] * bitmap.height).toInt())
            }

            TestPhotos.assertColour("$name top left", TestPhotos.RED, colourAt(0.1, 0.1))
            TestPhotos.assertColour("$name top right", TestPhotos.GREEN, colourAt(0.9, 0.1))
            TestPhotos.assertColour("$name bottom left", TestPhotos.BLUE, colourAt(0.1, 0.9))
            TestPhotos.assertColour("$name bottom right", TestPhotos.YELLOW, colourAt(0.9, 0.9))
        }
    }
}
