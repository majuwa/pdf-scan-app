package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSizeTest {
    private val full = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))

    @Test
    fun portraitPageIsCappedAt300Dpi() {
        val size = PageSize.of(full, 3000, 4000, PageFormat.A4)
        assertEquals(210.0, size.widthMm, 0.0)
        assertEquals(297.0, size.heightMm, 0.0)
        assertEquals(300.0, size.dpi, 1e-9)
        assertEquals(2480, size.widthPx)
        assertEquals(3507, size.heightPx)
    }

    @Test
    fun widerOutlineGivesLandscape() {
        val size = PageSize.of(full, 4000, 3000, PageFormat.A4)
        assertEquals(297.0, size.widthMm, 0.0)
        assertEquals(210.0, size.heightMm, 0.0)
        assertTrue(size.widthPx > size.heightPx)
    }

    @Test
    fun turningAPagePortraitToLandscape() {
        val size = PageSize.of(full.turned(1), 3000, 4000, PageFormat.A4)
        assertEquals(297.0, size.widthMm, 0.0)
    }

    @Test
    fun squareOutlineIsPortrait() {
        assertEquals(210.0, PageSize.of(full, 2000, 2000, PageFormat.A4).widthMm, 0.0)
    }

    @Test
    fun largeCustomSizeIsCappedAtTwelveMegapixels() {
        val size = PageSize.of(full, 8000, 8000, PageFormat.Custom(500.0, 500.0))
        assertTrue(size.dpi < 300.0)
        assertTrue(size.widthPx.toLong() * size.heightPx <= 12_000_000)
        assertTrue(size.widthPx.toLong() * size.heightPx > 11_980_000)
    }

    @Test
    fun smallPhotoIsNotEnlarged() {
        val size = PageSize.of(full, 1000, 1414, PageFormat.A4)
        assertTrue(size.widthPx <= 1000 && size.heightPx <= 1414)
        assertTrue(size.widthPx >= 998 && size.heightPx >= 1410)
        assertTrue(size.dpi < 122)
    }

    @Test
    fun squeezedPageUsesTheLowerResolutionOnBothAxes() {
        val width = Math.round(280 * 210 / 25.4).toInt()
        val height = Math.round(320 * 297 / 25.4).toInt()
        val size = PageSize.of(full, width, height, PageFormat.A4)
        assertEquals(280.0, size.dpi, 0.1)
        assertEquals(280.0, size.widthPx / (210 / 25.4), 0.2)
        assertEquals(280.0, size.heightPx / (297 / 25.4), 0.2)
    }

    @Test
    fun theLongerOfTwoOppositeEdgesCounts() {
        val trapezoid = Quad(Point(0.25, 0.0), Point(0.75, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))
        val size = PageSize.of(trapezoid, 1000, 2000, PageFormat.A4)
        assertEquals(1000 / (210 / 25.4), size.dpi, 1e-6)
    }

    @Test
    fun presetSizes() {
        assertEquals(148.0, PageFormat.A5.shortMm, 0.0)
        assertEquals(210.0, PageFormat.A5.longMm, 0.0)
        assertEquals(215.9, PageFormat.Letter.shortMm, 0.0)
        assertEquals(279.4, PageFormat.Letter.longMm, 0.0)
    }

    @Test
    fun customSizeIsAcceptedFromFiftyToFiveHundredMillimetres() {
        val format = PageFormat.customOrNull(500.0, 50.0)!!
        assertEquals(50.0, format.shortMm, 0.0)
        assertEquals(500.0, format.longMm, 0.0)
    }

    @Test
    fun invalidCustomSizesAreRejected() {
        assertNull(PageFormat.customOrNull(49.9, 100.0))
        assertNull(PageFormat.customOrNull(100.0, 500.1))
        assertNull(PageFormat.customOrNull(Double.NaN, 100.0))
        assertNull(PageFormat.customOrNull(100.0, null))
        assertThrows(IllegalArgumentException::class.java) { PageFormat.Custom(10.0, 100.0) }
    }
}
