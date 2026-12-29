package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Lines of small glyph-like strokes, so close that no tile is without ink. */
private fun dense(
    u: Double,
    v: Double,
): DoubleArray {
    val x = (u * 560).toInt()
    val y = (v * 784).toInt()
    val stroke = y % 11 < 6 && ((x / 2) * 7919 + (y / 3) * 104729) % 100 < 40
    return if (stroke) INK else WARM
}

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
        assertFalse(page.mask().judged)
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

    // Dim enough that paper under the sheen stays below the range in which the subtraction fades out.
    private fun sheenPage() = TestPage { u, v -> spot(scaled(text(u, v), 0.8), u, v, sheenCentre, 0.3, 0.12) }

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
        assertTrue(red(page.pixels[ink]) - red(result[ink]) > 20)
        assertTrue(red(page.pixels[paper]) - red(result[paper]) > 20)
        // Never darker than the same print without sheen.
        assertTrue(red(result[ink]) >= (0.8 * INK[0] * 255).toInt() - 1)
        assertTrue(red(result[paper]) >= (0.8 * WARM[0] * 255).toInt() - 1)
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

    @Test
    fun `mild sheen over dense text is found by its raised ink`() {
        val page = TestPage { u, v -> spot(scaled(dense(u, v), 0.8), u, v, sheenCentre, 0.3, 0.12) }
        val areas = page.areas()

        assertEquals(1, areas.size)
        assertTrue(areas.single().holds(sheenCentre.x, sheenCentre.y))
        val result = reduced(page)
        val lowered = page.pixels.indices.count { red(page.pixels[it]) - red(result[it]) > 15 }
        assertTrue(lowered > page.pixels.size / 20)
    }

    @Test
    fun `dense text without sheen is not glare, also in uneven light`() {
        assertEquals(emptyList<PageRect>(), TestPage { u, v -> dense(u, v) }.areas())
        assertEquals(emptyList<PageRect>(), TestPage { u, v -> scaled(dense(u, v), 0.55 + 0.5 * u) }.areas())
    }

    @Test
    fun `a full page photo with a sky is left as it is`() {
        val ground = noise()
        assertUnchanged(
            TestPage { u, v ->
                if (v < 0.6) {
                    spot(doubleArrayOf(0.45 + 0.2 * v, 0.6 + 0.2 * v, 0.9), u, v, Point(0.3, 0.25), 0.25, 0.3)
                } else {
                    ground(u, v)
                }
            },
        )
    }

    @Test
    fun `a light blue page with a white box is left as it is`() = assertUnchanged(boxed(doubleArrayOf(0.8, 0.88, 0.95)))

    @Test
    fun `a beige page with a white box is left as it is`() = assertUnchanged(boxed(doubleArrayOf(0.85, 0.78, 0.65)))

    @Test
    fun `a striped table is left as it is`() {
        assertUnchanged(
            TestPage { u, v ->
                when {
                    isInk(u, v) -> doubleArrayOf(0.12, 0.12, 0.12)
                    (v * 14).toInt() % 2 == 0 -> doubleArrayOf(0.8, 0.8, 0.8)
                    else -> doubleArrayOf(0.95, 0.95, 0.95)
                }
            },
        )
    }

    @Test
    fun `the subtraction fades out towards clipping without a ring`() {
        // A soft spot strong enough to clip its core.
        val page = TestPage { u, v -> spot(text(u, v), u, v, sheenCentre, 0.35, 0.3) }
        val result = reduced(page)

        // Along a row of blank paper from the clean page into the core.
        val row = page.height / 2 / 28 * 28 + 14
        val values = (0..page.width / 2).map { red(result[row * page.width + it]) }
        val before = (0..page.width / 2).map { red(page.pixels[row * page.width + it]) }
        assertTrue(before.last() >= 250)
        assertEquals(before.last(), values.last())
        // Where the photo gets brighter into the core, the result does not get darker again: no ring.
        val core = before.indexOfFirst { it >= 235 }
        assertTrue(values.drop(core).zipWithNext().all { (a, b) -> b >= a - 1 })
    }

    @Test
    fun `a ramp through the fade stays monotonic`() {
        val page = sheenPage()
        val sheen = SheenReduction.of(page.pixels, page.mask())
        val levels = 200..255
        val results =
            levels.map { level ->
                val pixels = IntArray(page.width * page.height) { opaque(level, level, level) }
                sheen.apply(pixels, page.width, page.height, 0, page.height)
                red(pixels[page.height / 2 * page.width + page.width / 2])
            }

        assertTrue(results.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(results.first() < levels.first)
        assertEquals(255, results.last())
    }

    @Test
    fun `the runs of a mask cover its tiles and not the box around them`() {
        val set = setOf(0, 2, 4, 5, 6)
        val mask = GlareMask(56, 56, 4, 4, BooleanArray(16) { it in set })

        assertEquals(
            listOf(
                PageRect(0.0, 0.0, 0.25, 0.25),
                PageRect(0.5, 0.0, 0.75, 0.25),
                PageRect(0.0, 0.25, 0.75, 0.5),
            ),
            mask.runs(),
        )
    }

    private fun assertUnchanged(page: TestPage) = assertArrayEquals(page.pixels, reduced(page))

    private fun boxed(paper: DoubleArray) =
        TestPage { u, v ->
            when {
                isInk(u, v) -> doubleArrayOf(0.12, 0.12, 0.12)
                u in 0.2..0.8 && v in 0.3..0.6 -> doubleArrayOf(0.97, 0.97, 0.97)
                else -> paper
            }
        }
}
