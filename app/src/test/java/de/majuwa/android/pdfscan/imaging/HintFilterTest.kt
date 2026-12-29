package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HintFilterTest {
    private val filter = HintFilter()

    private fun check(
        blurred: Boolean = false,
        glare: Boolean = false,
        tilted: Boolean = false,
    ) = filter.update(blurred, glare, tilted)

    @Test
    fun `a hint appears after two checks and goes after two without its fault`() {
        assertNull(check(glare = true))
        assertEquals(CaptureHint.GLARE, check(glare = true))
        assertEquals(CaptureHint.GLARE, check())
        assertNull(check())
    }

    @Test
    fun `one check in between does not count`() {
        check(glare = true)
        check(glare = true)

        assertEquals(CaptureHint.GLARE, check())
        assertEquals(CaptureHint.GLARE, check(glare = true))
        assertEquals(CaptureHint.GLARE, check())
    }

    @Test
    fun `alternating frames show nothing`() {
        repeat(4) {
            assertNull(check(blurred = true, glare = true, tilted = true))
            assertNull(check())
        }
    }

    @Test
    fun `blur comes before glare and tilt last`() {
        check(blurred = true, glare = true, tilted = true)
        assertEquals(CaptureHint.BLUR, check(blurred = true, glare = true, tilted = true))
        check(glare = true, tilted = true)
        assertEquals(CaptureHint.GLARE, check(glare = true, tilted = true))
        check(tilted = true)
        assertEquals(CaptureHint.TILT, check(tilted = true))
    }
}
