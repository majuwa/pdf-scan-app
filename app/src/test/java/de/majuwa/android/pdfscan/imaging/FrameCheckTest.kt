package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val WIDTH = 640
private const val HEIGHT = 480
private const val PAPER = 200
private const val INK = 40
private const val CLIPPED = 255

class FrameCheckTest {
    private fun frame(value: (x: Int, y: Int) -> Int): LumaFrame =
        LumaFrame(ByteArray(WIDTH * HEIGHT) { value(it % WIDTH, it / WIDTH).toByte() }, WIDTH, HEIGHT)

    /** Lines of strokes, three pixels wide. */
    private fun print(
        x: Int,
        y: Int,
        ink: Int = INK,
    ): Int = if (y % 24 < 12 && x % 9 < 3) ink else PAPER

    /** The mean over a square, as a picture that is out of focus by [radius] pixels to each side. */
    private fun blurred(
        radius: Int,
        value: (Int, Int) -> Int,
    ) = frame { x, y ->
        var sum = 0
        for (dy in -radius..radius) {
            for (dx in -radius..radius) sum += value((x + dx).coerceAtLeast(0), (y + dy).coerceAtLeast(0))
        }
        sum / ((2 * radius + 1) * (2 * radius + 1))
    }

    private fun spot(
        x: Int,
        y: Int,
        centreX: Int,
        centreY: Int,
        radius: Double,
    ): Int = if (hypot((x - centreX).toDouble(), (y - centreY).toDouble()) < radius) CLIPPED else print(x, y)

    @Test
    fun `a clipped spot on a normal page is glare`() {
        assertTrue(FrameCheck.check(frame { x, y -> spot(x, y, 300, 220, 50.0) }).glare)
    }

    @Test
    fun `a large spot is glare too`() {
        assertTrue(FrameCheck.check(frame { x, y -> spot(x, y, 320, 240, 100.0) }).glare)
    }

    @Test
    fun `an evenly lit page has no glare, also when it is bright`() {
        assertFalse(FrameCheck.check(frame { x, y -> print(x, y) }).glare)
        assertFalse(FrameCheck.check(frame { _, _ -> 245 }).glare)
    }

    @Test
    fun `an overexposed picture has no glare`() {
        assertFalse(FrameCheck.check(frame { _, _ -> CLIPPED }).glare)
        assertFalse(FrameCheck.check(frame { x, y -> spot(x, y, 320, 240, 180.0) }).glare)
    }

    @Test
    fun `a spot outside the middle does not count`() {
        assertFalse(FrameCheck.check(frame { x, y -> spot(x, y, 0, 0, 60.0) }).glare)
    }

    @Test
    fun `sharp print is not blurred`() {
        assertFalse(FrameCheck.check(frame { x, y -> print(x, y) }).blurred)
    }

    @Test
    fun `print that is spread over several pixels is blurred`() {
        // Strokes that are wide enough to keep their contrast.
        val print = { x: Int, y: Int -> if (y % 48 < 24 && (x + 8) % 32 < 16) INK else PAPER }

        assertFalse(FrameCheck.check(frame(print)).blurred)
        assertTrue(FrameCheck.check(blurred(3, print)).blurred)
    }

    @Test
    fun `print with little contrast or no print says nothing`() {
        val pale = { x: Int, y: Int -> print(x, y, ink = PAPER - 30) }

        assertFalse(FrameCheck.check(blurred(3, pale)).blurred)
        assertFalse(FrameCheck.check(frame { _, _ -> PAPER }).blurred)
    }

    @Test
    fun `a frame that is smaller than a tile says nothing`() {
        val state = FrameCheck.check(LumaFrame(ByteArray(100), 10, 10))

        assertEquals(FrameState(glare = false, blurred = false), state)
    }

    @Test
    fun `the tilt is the angle from level, whichever side is up`() {
        fun tilt(degrees: Double): Double? {
            val angle = Math.toRadians(degrees)
            return tiltDegrees(9.81 * sin(angle), 0.0, 9.81 * cos(angle))
        }

        assertEquals(0.0, checkNotNull(tilt(0.0)), 0.001)
        assertEquals(0.0, checkNotNull(tilt(180.0)), 0.001)
        assertEquals(20.0, checkNotNull(tilt(20.0)), 0.001)
        assertEquals(80.0, checkNotNull(tilt(80.0)), 0.001)
        assertNull(tiltDegrees(0.0, 0.0, 0.0))
        assertFalse(isTilted(tilt(0.0)))
        assertTrue(isTilted(tilt(20.0)))
        assertFalse(isTilted(tilt(80.0)))
        assertFalse(isTilted(null))
    }
}
