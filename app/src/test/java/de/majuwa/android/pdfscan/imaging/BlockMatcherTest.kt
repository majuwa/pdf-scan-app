package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

private const val SIZE = 128
private const val BLOCK = 32
private const val SEARCH = 6

class BlockMatcherTest {
    private val lattice = Random(5).let { random -> DoubleArray(64 * 64) { random.nextDouble(40.0, 220.0) } }

    /** Smooth blobs of 6 pixels, so that a shift of part of a pixel can be told. */
    private fun blobs(
        x: Double,
        y: Double,
    ): Double {
        fun node(
            column: Int,
            row: Int,
        ) = lattice[row.mod(64) * 64 + column.mod(64)]
        val column = kotlin.math.floor(x / 6).toInt()
        val row = kotlin.math.floor(y / 6).toInt()
        val fx = x / 6 - column
        val fy = y / 6 - row
        val sx = fx * fx * (3 - 2 * fx)
        val sy = fy * fy * (3 - 2 * fy)
        val above = node(column, row) + (node(column + 1, row) - node(column, row)) * sx
        val below = node(column, row + 1) + (node(column + 1, row + 1) - node(column, row + 1)) * sx
        return above + (below - above) * sy
    }

    private fun picture(
        margin: Int,
        value: (x: Double, y: Double) -> Double,
    ): LumaPicture {
        val side = SIZE + 2 * margin
        return LumaPicture(
            ByteArray(side * side) {
                (value((it % side - margin).toDouble(), (it / side - margin).toDouble()) + 0.5)
                    .toInt()
                    .coerceIn(0, 255)
                    .toByte()
            },
            side,
            side,
        )
    }

    private fun match(
        reference: (x: Double, y: Double) -> Double,
        other: (x: Double, y: Double) -> Double,
    ) = matchBlocks(picture(0, reference), picture(SEARCH, other), Blocks(BLOCK, BLOCK, SEARCH), {})

    @Test
    fun `a known shift is found to a fifth of a pixel, also in other light`() {
        val found = match(::blobs) { x, y -> 30 + 0.6 * blobs(x - 2.4, y + 1.7) }

        assertEquals(16, found.size)
        found.forEach {
            assertTrue(it.matched)
            assertTrue("dx ${it.dx}", abs(it.dx - 2.4) < 0.2)
            assertTrue("dy ${it.dy}", abs(it.dy + 1.7) < 0.2)
        }
    }

    @Test
    fun `a blank block tells nothing`() {
        assertEquals(0, match({ _, _ -> 200.0 }, { _, _ -> 200.0 }).size)
    }

    @Test
    fun `repeated lines have no clear place`() {
        val lines = { _: Double, y: Double -> if (y.mod(8.0) < 3) 40.0 else 200.0 }

        match(lines, lines).forEach { assertTrue(!it.matched) }
    }

    @Test
    fun `halving takes the mean of four pixels`() {
        val half = LumaPicture(byteArrayOf(0, 100, 10, 30), 2, 2).half()

        assertEquals(1, half.width)
        assertEquals(35, half[0, 0])
    }
}
