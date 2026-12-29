package de.majuwa.android.pdfscan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExportNameTest {
    @Test
    fun `the name of the scan names the file`() {
        assertEquals("Rhinluch.pdf", exportFileName("Rhinluch"))
        assertEquals("Heft 3_26.pdf", exportFileName("Heft 3/26"))
        assertEquals("a_b_c_d_e_f_g_h_i_j.pdf", exportFileName("a/b\\c:d*e?f\"g<h>i|j"))
        assertEquals("hidden.pdf", exportFileName(" ..hidden. . "))
    }

    @Test
    fun `without a usable name there is none`() {
        assertNull(exportFileName(null))
        assertNull(exportFileName(" . .. "))
    }
}
