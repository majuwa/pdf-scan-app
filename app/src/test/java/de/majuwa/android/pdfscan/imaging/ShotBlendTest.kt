package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

private const val COLUMNS = 6
private const val ROWS = 5
private const val WIDTH = COLUMNS * 14
private const val HEIGHT = ROWS * 14

class ShotBlendTest {
    private val grid = GlareMask(WIDTH, HEIGHT, COLUMNS, ROWS, BooleanArray(COLUMNS * ROWS))

    // Shot 1 in the middle left, shot 2 beside it.
    private val labels =
        IntArray(COLUMNS * ROWS) {
            val column = it % COLUMNS
            val row = it / COLUMNS
            when {
                row !in 1..3 -> 0
                column in 1..2 -> 1
                column == 3 -> 2
                else -> 0
            }
        }
    private val neutral = DoubleArray((COLUMNS + 1) * (ROWS + 1) * CHANNELS) { 1.0 }
    private val blend = ShotBlend(grid, labels, listOf(neutral, neutral))

    private fun filled(value: Int) = IntArray(WIDTH * HEIGHT) { opaque(value, value, value) }

    private fun blended(
        band: Int,
        other: IntArray = filled(200),
    ): IntArray {
        val page = filled(100)
        for (shot in blend.shots) {
            for (row in 0 until HEIGHT step band) {
                val rows = minOf(band, HEIGHT - row)
                val own = page.copyOfRange(row * WIDTH, (row + rows) * WIDTH)
                blend.apply(shot, own, other.copyOfRange(row * WIDTH, (row + rows) * WIDTH), WIDTH, HEIGHT, row, rows)
                own.copyInto(page, row * WIDTH)
            }
        }
        return page
    }

    @Test
    fun `bands give the same as the whole page`() {
        assertArrayEquals(blended(HEIGHT), blended(9))
    }

    @Test
    fun `the weights of all shots sum to one`() {
        // The same pictures from every shot stay the same after blending.
        assertArrayEquals(filled(100), blended(HEIGHT, other = filled(100)))
    }

    @Test
    fun `inside its tiles a shot has all the weight, away from them none`() {
        val page = blended(HEIGHT)

        assertEquals(200, red(page[35 * WIDTH + 28]))
        assertEquals(200, red(page[35 * WIDTH + 42]))
        assertEquals(100, red(page[5 * WIDTH + 5]))
        assertEquals(100, red(page[35 * WIDTH + 75]))
    }

    @Test
    fun `the window holds the tiles of a shot and one around them`() {
        val window = blend.window(2)

        assertEquals(2.0 / COLUMNS, window.left, 1e-9)
        assertEquals(5.0 / COLUMNS, window.right, 1e-9)
        assertEquals(0.0, window.top, 1e-9)
        assertEquals(1.0, window.bottom, 1e-9)
    }
}
