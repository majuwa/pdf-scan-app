package de.majuwa.android.pdfscan.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraAccessTest {
    @Test
    fun `a granted permission is seen from every state`() {
        CameraAccess.entries.forEach { assertEquals(CameraAccess.GRANTED, accessAfterCheck(it, granted = true)) }
    }

    @Test
    fun `a withdrawn permission can be asked for, a refusal for good stays`() {
        assertEquals(CameraAccess.DENIED, accessAfterCheck(CameraAccess.GRANTED, granted = false))
        assertEquals(CameraAccess.DENIED, accessAfterCheck(CameraAccess.DENIED, granted = false))
        assertEquals(CameraAccess.BLOCKED, accessAfterCheck(CameraAccess.BLOCKED, granted = false))
    }

    @Test
    fun `the answer says whether Android would ask again`() {
        assertEquals(CameraAccess.GRANTED, accessAfterRequest(granted = true, rationale = false))
        assertEquals(CameraAccess.DENIED, accessAfterRequest(granted = false, rationale = true))
        assertEquals(CameraAccess.BLOCKED, accessAfterRequest(granted = false, rationale = false))
    }
}
