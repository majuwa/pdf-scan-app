package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Adds [light] to [colour] inside a soft round spot; [radius] is in page widths. */
private fun spot(
    colour: DoubleArray,
    u: Double,
    v: Double,
    centre: Point,
    radius: Double,
    light: Double,
): DoubleArray {
    // The page is 1.4 times as high as wide.
    val distance = hypot(u - centre.x, (v - centre.y) * 1.4) / radius
    val strength = light * ((1 - distance) / 0.3).coerceIn(0.0, 1.0)
    return DoubleArray(3) { minOf(1.0, colour[it] + strength) }
}

private val INK = scaled(WARM, 0.15)

private fun text(
    u: Double,
    v: Double,
): DoubleArray = if (isInk(u, v)) INK else WARM

private fun TestPage.mask(): GlareMask = GlareDetector.detect(pixels, width, height)

private fun TestPage.areas(): List<PageRect> = mask().areas()

private fun PageRect.holds(
    u: Double,
    v: Double,
) = u in left..right && v in top..bottom

private fun PageRect.size() = (right - left) * (bottom - top)

class GlareTest {
    @Test
    fun `a washed out spot on a text page is reported`() {
        val centre = Point(0.3, 0.3)
        val areas = TestPage { u, v -> spot(text(u, v), u, v, centre, 0.2, 0.5) }.areas()

        assertEquals(1, areas.size)
        assertTrue(areas.single().holds(centre.x, centre.y))
        assertTrue(areas.single().size() < 0.2)
    }

    @Test
    fun `a large spot does not become the paper`() {
        val centre = Point(0.5, 0.5)
        val areas = TestPage { u, v -> spot(text(u, v), u, v, centre, 0.32, 0.5) }.areas()

        assertEquals(1, areas.size)
        assertTrue(areas.single().holds(centre.x, centre.y))
        assertTrue(areas.single().size() in 0.1..0.3)
    }

    @Test
    fun `uneven light is not glare`() {
        val page = TestPage { u, v -> scaled(text(u, v), 0.55 + 0.5 * u) }

        assertEquals(emptyList<PageRect>(), page.areas())
    }

    @Test
    fun `bright even paper is not glare`() {
        val white = doubleArrayOf(1.0, 1.0, 0.99)
        val page =
            TestPage { u, v ->
                when {
                    u in 0.1..0.5 && v in 0.6..0.9 -> doubleArrayOf(0.3, 0.4, 0.5)
                    isInk(u, v) -> INK
                    else -> white
                }
            }

        assertEquals(emptyList<PageRect>(), page.areas())
    }

    @Test
    fun `a dark photo page has no glare`() {
        val dark = noise()
        val page = TestPage { u, v -> scaled(dark(u, v), 0.3) }

        assertEquals(emptyList<PageRect>(), page.areas())
    }

    @Test
    fun `white text on a photo is not glare`() {
        val photo = noise()
        val page =
            TestPage { u, v ->
                if (v in 0.4..0.5 && isInk(u, v % 0.035)) doubleArrayOf(1.0, 1.0, 1.0) else scaled(photo(u, v), 0.6)
            }

        assertEquals(emptyList<PageRect>(), page.areas())
    }

    @Test
    fun `a clipped spot on a page without paper is reported`() {
        val photo = noise()
        val centre = Point(0.5, 0.4)
        val areas = TestPage { u, v -> spot(scaled(photo(u, v), 0.8), u, v, centre, 0.2, 2.0) }.areas()

        assertEquals(1, areas.size)
        assertTrue(areas.single().holds(centre.x, centre.y))
    }

    private val sheenCentre = Point(0.5, 0.5)

    private fun sheenPage() = TestPage { u, v -> spot(text(u, v), u, v, sheenCentre, 0.3, 0.12) }

    private fun reduced(page: TestPage): IntArray =
        page.pixels.copyOf().also {
            SheenReduction.of(page.pixels, page.mask()).apply(it, page.width, page.height, 0, page.height)
        }

    @Test
    fun `mild sheen is lowered and the area is still reported`() {
        val page = sheenPage()
        val result = reduced(page)

        // A pixel with ink and the paper next to it, in the middle of the spot.
        val x = page.width / 2 / 7 * 7
        val y = page.height / 2 / 28 * 28
        val ink = y * page.width + x
        val paper = ink + 10 * page.width
        println(
            "DBG ${red(
                page.pixels[ink],
            )} ${red(result[ink])} ${red(page.pixels[paper])} ${red(result[paper])} ${page.areas()}",
        )
        assertTrue(red(page.pixels[ink]) - red(result[ink]) > 20)
        assertTrue(red(page.pixels[paper]) - red(result[paper]) > 20)
        // Never darker than the same print without sheen.
        assertTrue(red(result[ink]) >= (INK[0] * 255).toInt() - 1)
        assertTrue(red(result[paper]) >= (WARM[0] * 255).toInt() - 1)
        assertEquals(1, page.areas().size)
    }

    @Test
    fun `only pixels inside the mask change, and none gets brighter`() {
        val page = sheenPage()
        val mask = page.mask()
        val result = reduced(page)

        val areas = mask.areas()
        result.indices.filter { result[it] != page.pixels[it] }.forEach {
            val u = (it % page.width + 0.5) / page.width
            val v = (it / page.width + 0.5) / page.height
            assertTrue(areas.any { area -> area.holds(u, v) })
            assertTrue(red(result[it]) <= red(page.pixels[it]))
            assertTrue(green(result[it]) <= green(page.pixels[it]))
            assertTrue(blue(result[it]) <= blue(page.pixels[it]))
        }
    }

    @Test
    fun `clipped pixels stay as they are`() {
        val page = TestPage { u, v -> spot(text(u, v), u, v, sheenCentre, 0.3, 0.5) }
        val result = reduced(page)

        val clipped = page.pixels.indices.filter { red(page.pixels[it]) >= 250 }
        assertTrue(clipped.isNotEmpty())
        assertArrayEquals(
            clipped.map { page.pixels[it] }.toIntArray(),
            clipped.map { result[it] }.toIntArray(),
        )
    }

    @Test
    fun `bands give the same result as the whole page`() {
        val page = sheenPage()
        val sheen = SheenReduction.of(page.pixels, page.mask())
        val bands = page.pixels.copyOf()
        for (row in 0 until page.height step 100) {
            val rows = minOf(100, page.height - row)
            val band = bands.copyOfRange(row * page.width, (row + rows) * page.width)
            sheen.apply(band, page.width, page.height, row, rows)
            band.copyInto(bands, row * page.width)
        }

        assertArrayEquals(reduced(page), bands)
    }

    @Test
    fun `a page without glare is left as it is`() {
        val page = TestPage { u, v -> text(u, v) }

        assertArrayEquals(page.pixels, reduced(page))
    }
}
