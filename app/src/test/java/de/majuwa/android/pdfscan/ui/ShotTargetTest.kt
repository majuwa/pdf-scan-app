package de.majuwa.android.pdfscan.ui

import androidx.lifecycle.SavedStateHandle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.FIRST_SCAN_ID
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

    @Test
    fun `a second result of the picker goes where the first went`() {
        val saved = SavedStateHandle()
        PickTarget(saved).prepare("page", "scan-b")

        repeat(2) {
            assertEquals("scan-b", PickTarget(saved).scanId)
            assertEquals("page", PickTarget(saved).shotPage)
        }
        PickTarget(saved).prepare(null, "scan-c")
        assertEquals("scan-c", PickTarget(saved).scanId)
        assertEquals("page", PickTarget(saved).shotPage)
    }

    @Test
    fun `a picker that was opened before there were several scans means the first one`() {
        assertEquals(FIRST_SCAN_ID, PickTarget(SavedStateHandle()).scanId)
    }

    @Test
    fun `a filled page that cannot be shown is said, unless retyping says so itself`() {
        assertEquals(R.string.fill_failed, fillFailureNote(fill = true, retyping = false, Loaded.Failed))
        assertNull(fillFailureNote(fill = true, retyping = true, Loaded.Failed))
        assertNull(fillFailureNote(fill = false, retyping = false, Loaded.Failed))
        assertNull(fillFailureNote(fill = true, retyping = false, Loaded.Busy))
    }
}
