package de.majuwa.android.pdfscan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShotTargetTest {
    private var stored: String? = null

    private fun target() = ShotTarget({ stored }) { stored = it }

    @Test
    fun `the kept page survives a new object and is given out once`() {
        target().keep("page")

        assertEquals("page", target().current())
        assertEquals("page", target().take())
        assertNull(target().take())
    }

    @Test
    fun `a capture for a new page forgets the page before`() {
        target().keep("page")
        target().keep(null)

        assertNull(target().current())
    }

    @Test
    fun `the camera leads back to the page that was to get the shot`() {
        assertEquals(Screen.Editor("page"), leaveCamera("page"))
        assertEquals(Screen.Pages, leaveCamera(null))
    }
}
