package de.majuwa.android.pdfscan.fill

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val X = 700
private const val Y = 900

/** The radius within which the drawn spot is brighter than the detector's limit. */
private const val MARKED = 100

class BackgroundFillTest {
    private fun spot(change: GlossyPage.() -> Unit = {}): GlossyPage =
        GlossyPage().apply {
            glare(X, Y)
            change()
        }

    private fun GlossyPage.found() = candidates(mask(X, Y, MARKED))

    private fun GlossyPage.filled(band: Int = height): IntArray {
        val patch = found().single()
        val result = pixels.copyOf()
        for (row in 0 until height step band) {
            val rows = minOf(band, height - row)
            val part = result.copyOfRange(row * width, (row + rows) * width)
            patch.apply(part, width, height, row, rows)
            part.copyInto(result, row * width)
        }
        return result
    }

    @Test
    fun `a spot in an even gradient qualifies`() {
        assertEquals(1, spot().found().size)
    }

    @Test
    fun `a spot qualifies with a little grain`() {
        assertEquals(1, spot { noise(0.004) }.found().size)
    }

    @Test
    fun `a spot as the glare detector marks it qualifies`() {
        val page = spot()

        assertEquals(1, page.candidates(page.detected()).size)
    }

    @Test
    fun `the spot gets the colour of the gradient`() {
        val page = spot()

        val filled = page.filled()

        for (y in Y - 140 until Y + 140) {
            for (x in X - 140 until X + 140) {
                val expected = page.background(x, y)
                for (channel in 0 until 3) {
                    val off = abs(channel(filled[y * page.width + x], channel) - channel(expected, channel))
                    assertTrue("$x $y $channel $off", off <= 0.04)
                }
            }
        }
    }

    @Test
    fun `only pixels of the area change and none leaves the range of the surroundings`() {
        val page = spot()
        val area = page.found().single().area

        val filled = page.filled()

        var changed = 0
        filled.indices.filter { filled[it] != page.pixels[it] }.forEach {
            val u = (it % page.width + 0.5) / page.width
            val v = (it / page.width + 0.5) / page.height
            assertTrue(u in area.left..area.right && v in area.top..area.bottom)
            assertTrue(channel(filled[it], 0) in 0.54..0.66)
            changed++
        }
        assertTrue(changed > 1000)
    }

    @Test
    fun `filling in bands gives the same as in one piece`() {
        val page = spot { noise(0.004) }

        assertArrayEquals(page.filled(), page.filled(band = 128))
    }

    @Test
    fun `a pixel darker than the surroundings is not painted over`() {
        val page = spot()
        val patch = page.found().single()
        val changed = page.pixels.copyOf()
        changed[Y * page.width + X] = colour(0.2, 0.2, 0.2)

        patch.apply(changed, page.width, page.height, 0, page.height)

        assertEquals(colour(0.2, 0.2, 0.2), changed[Y * page.width + X])
    }

    private fun assertLeftAlone(change: GlossyPage.() -> Unit) {
        assertEquals(0, spot(change).found().size)
    }

    @Test
    fun `an edge through the spot keeps it`() {
        assertLeftAlone { rectangle(X - 4, Y - 250, 250, 500, fade = 0.1) }
    }

    @Test
    fun `an object in the surroundings keeps it`() {
        assertLeftAlone { rectangle(X + 150, Y - 10, 30, 20, grey = 0.25) }
    }

    @Test
    fun `a thin line into the spot keeps it`() {
        assertLeftAlone { rectangle(X + 60, Y, 200, 2, fade = 0.2) }
    }

    @Test
    fun `faint letters in the spot keep it`() {
        for (left in listOf(X - 60, X - 20, X + 30)) {
            assertEquals(0, spot { rectangle(left, Y - 10, 5, 24, fade = 0.05) }.found().size)
        }
    }

    @Test
    fun `letters in the washed out middle keep it`() {
        assertLeftAlone { rectangle(X - 10, Y - 10, 6, 24, fade = 0.05) }
    }

    @Test
    fun `a single faint dot keeps it`() {
        assertLeftAlone { rectangle(X + 50, Y + 20, 6, 6, fade = 0.08) }
    }

    @Test
    fun `a white box is not taken for glare`() {
        val page = GlossyPage()
        page.rectangle(X - 90, Y - 60, 180, 120, grey = 0.98)

        assertEquals(0, page.found().size)
    }

    @Test
    fun `a soft bright patch that is not washed out keeps its place`() {
        val page = GlossyPage()
        page.glare(X, Y)
        // Half of the light: nowhere near white.
        page.pixels.indices.forEach {
            val background = page.background(it % page.width, it / page.width)
            val values = DoubleArray(3) { c -> (channel(page.pixels[it], c) + channel(background, c)) / 2 }
            page.pixels[it] = colour(values[0], values[1], values[2])
        }

        assertEquals(0, page.found().size)
    }

    @Test
    fun `uneven surroundings keep it`() {
        assertLeftAlone {
            for (column in 0 until 40) rectangle(X - 400 + column * 20, Y + 130, 10, 80, fade = 0.08)
        }
    }

    @Test
    fun `a spot at the page border is left`() {
        val page = GlossyPage()
        page.glare(40, Y)

        assertEquals(0, page.candidates(page.mask(40, Y, MARKED)).size)
    }

    @Test
    fun `a large spot is left`() {
        val page = GlossyPage()
        page.glare(X, Y, core = 250, edge = 450)

        assertEquals(0, page.candidates(page.mask(X, Y, 380)).size)
    }

    @Test
    fun `other glare next to it keeps the spot`() {
        val page = spot { glare(X + 250, Y, core = 10, edge = 60) }
        val both =
            page.mask(X, Y, MARKED).also { mask ->
                val other = page.mask(X + 200, Y, 30)
                other.tiles.indices
                    .filter { other.tiles[it] }
                    .forEach { mask.tiles[it] = true }
            }

        assertEquals(0, page.candidates(both).size)
    }

    @Test
    fun `nothing is done on a page where glare cannot be judged`() {
        val page = spot()

        assertEquals(0, page.candidates(page.mask(X, Y, MARKED, judged = false)).size)
    }
}
