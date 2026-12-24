package de.majuwa.android.pdfscan.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** On the device, because Android's regular expressions differ from those of the JVM. */
@RunWith(AndroidJUnit4::class)
class CustomSizeDeviceTest {
    @Test
    fun digitsOfOtherScriptsAreRefused() {
        // 210 in Arabic-Indic and in full width digits.
        assertNull(parseSide("\u0662\u0661\u0660"))
        assertNull(parseSide("\uFF12\uFF11\uFF10"))
    }
}
