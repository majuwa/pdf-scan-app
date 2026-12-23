package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.imaging.PageMap
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Test

private const val TOLERANCE = 1e-9

class PhotoGeometryTest {
    /** The stored position of the upright point (0.2, 0.1), worked out by hand from the EXIF definitions. */
    private val expected =
        mapOf(
            1 to Point(0.2, 0.1),
            2 to Point(0.8, 0.1),
            3 to Point(0.8, 0.9),
            4 to Point(0.2, 0.9),
            5 to Point(0.1, 0.2),
            6 to Point(0.1, 0.8),
            7 to Point(0.9, 0.8),
            8 to Point(0.9, 0.2),
        )

    @Test
    fun mapsAllEightOrientations() {
        expected.forEach { (exif, stored) ->
            val orientation = Orientation.fromExif(exif)
            val result = orientation.toStored(Point(0.2, 0.1))

            assertEquals(exif, orientation.exif)
            assertEquals("x of $exif", stored.x, result.x, TOLERANCE)
            assertEquals("y of $exif", stored.y, result.y, TOLERANCE)
            assertEquals(exif >= 5, orientation.swapsSides)
        }
    }

    @Test
    fun unknownOrientationMeansUpright() {
        assertEquals(Orientation.NORMAL, Orientation.fromExif(0))
        assertEquals(Orientation.NORMAL, Orientation.fromExif(9))
    }

    @Test
    fun reducesByTheLargestPowerOfTwoThatKeepsTheResolution() {
        assertEquals(1, sampleSize(0.5, 100, 100))
        assertEquals(1, sampleSize(1.99, 100, 100))
        assertEquals(2, sampleSize(2.0, 100, 100))
        assertEquals(2, sampleSize(1.9999999, 100, 100))
        assertEquals(4, sampleSize(7.9, 100, 100))
    }

    @Test
    fun reducesFurtherAboveTheMemoryLimit() {
        assertEquals(1, sampleSize(1.0, 6000, 4000))
        assertEquals(2, sampleSize(1.0, 6001, 4000))
        assertEquals(2, sampleSize(1.5, 8160, 6120))
        assertEquals(4, sampleSize(1.0, 16000, 12000))
    }

    @Test
    fun theRegionHoldsTheTurnedOutline() {
        val outline = Quad(Point(0.2, 0.1), Point(0.6, 0.1), Point(0.6, 0.5), Point(0.2, 0.5))

        assertEquals(PixelRect(199, 49, 601, 251), storedRegion(outline, Orientation.NORMAL, 1000, 500))
        assertEquals(PixelRect(99, 199, 501, 401), storedRegion(outline, Orientation.ROTATE_90, 1000, 500))
    }

    @Test
    fun theRegionStaysInsideTheImage() {
        val whole = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))

        assertEquals(PixelRect(0, 0, 101, 99), storedRegion(whole, Orientation.ROTATE_180, 101, 99))
        assertEquals(PixelRect(0, 0, 101, 99), PixelRect(1, 3, 101, 99).aligned(4, 101, 99))
        assertEquals(PixelRect(4, 8, 16, 20), PixelRect(5, 9, 13, 17).aligned(4, 101, 99))
    }

    @Test
    fun mapsIntoTheDecodedRegion() {
        val identity =
            PageMap { u, v, out ->
                out[0] = u
                out[1] = v
            }
        val map = RegionMap(identity, Orientation.ROTATE_90, 1000, 500, PixelRect(100, 200, 500, 400))
        val out = DoubleArray(2)

        map.map(0.2, 0.1, out)

        // Stored position (0.1, 0.8) is pixel (100, 400).
        assertEquals(0.0, out[0], TOLERANCE)
        assertEquals(1.0, out[1], TOLERANCE)
    }
}
