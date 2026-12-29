package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.imaging.blue
import de.majuwa.android.pdfscan.imaging.green
import de.majuwa.android.pdfscan.imaging.opaque
import de.majuwa.android.pdfscan.imaging.red
import de.majuwa.android.pdfscan.text.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SIZE = 1000

class CropsTest {
    private val region = Region(listOf(0), listOf(Box(0.1, 0.1, 0.5, 0.4)))

    /** Golden glare with faint text: only the blue channel tells the two apart. */
    private fun cut(bounds: PixelRect) =
        Raster(
            IntArray(bounds.width * bounds.height) {
                val dark = (it % bounds.width) % 10 < 3
                opaque(250, 230, if (dark) 120 else 180)
            },
            bounds.width,
            bounds.height,
        )

    private fun made(variant: Variant): Pair<Raster, Raster> {
        val bounds = cropBounds(region, variant, SIZE, SIZE)
        return pictures(cut(bounds), bounds, region, variant, SIZE, SIZE)
    }

    @Test
    fun `the second reading has other margins and scale`() {
        val first = cropBounds(region, Variant.FIRST, SIZE, SIZE)
        val second = cropBounds(region, Variant.SECOND, SIZE, SIZE)

        assertTrue(second.width > first.width && second.top < first.top)
        assertNotEquals(made(Variant.FIRST).first.width, made(Variant.SECOND).first.width)
    }

    @Test
    fun `outside the lines everything is paper`() {
        val (colour, _) = made(Variant.SECOND)

        val corner = colour.pixels.first()
        assertEquals(listOf(250, 230, 180), listOf(red(corner), green(corner), blue(corner)))
    }

    @Test
    fun `the grey picture uses the channel with the contrast and raises it`() {
        val (_, grey) = made(Variant.FIRST)

        val row = (0 until grey.width).map { red(grey.pixels[grey.width * (grey.height / 2) + it]) }
        assertTrue(row.max() - row.min() > 60)
    }

    @Test
    fun `the edges keep their limits`() {
        listOf(
            Box(0.0, 0.0, 1.0, 1.0) to 3000,
            Box(0.0, 0.5, 0.02, 0.51) to 1000,
            Box(0.0, 0.5, 1.0, 0.502) to 3000,
        ).forEach { (box, side) ->
            val area = Region(listOf(0), listOf(box))
            val bounds = cropBounds(area, Variant.FIRST, side, side)

            val (colour, grey) = pictures(cut(bounds), bounds, area, Variant.FIRST, side, side)

            assertTrue(maxOf(colour.width, colour.height) <= 2000)
            assertTrue(minOf(colour.width, colour.height) >= 200)
            assertEquals(colour.pixels.size, grey.pixels.size)
        }
    }

    @Test
    fun `an even area stays even enough`() {
        val even = clahe(IntArray(64 * 64) { 200 }, 64, 64, 6.0)

        assertEquals(1, even.distinct().size)
    }
}
