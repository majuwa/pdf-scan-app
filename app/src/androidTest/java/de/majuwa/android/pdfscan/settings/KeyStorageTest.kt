package de.majuwa.android.pdfscan.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val KEY = "sk-or-v1-device-test"

@RunWith(AndroidJUnit4::class)
class KeyStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = ModelSettings(AppPreferences(context), KeystoreCipher("test-key"))

    @After
    fun remove() = settings.removeKey()

    @Test
    fun theKeyComesBackFromTheKeystore() {
        assertTrue(settings.saveKey(KEY))

        assertEquals(KEY, ModelSettings(AppPreferences(context), KeystoreCipher("test-key")).key())
        val stored = context.getSharedPreferences("models", 0).all.values
        assertFalse(stored.any { KEY in it.toString() })

        settings.removeKey()
        assertNull(settings.key())
    }

    @Test
    fun encryptionUsesANewVectorAndAnotherKeyCannotRead() {
        val cipher = KeystoreCipher("test-key")

        assertNotEquals(cipher.encrypt(KEY.toByteArray()).toList(), cipher.encrypt(KEY.toByteArray()).toList())
        assertTrue(settings.saveKey(KEY))
        assertNull(ModelSettings(AppPreferences(context), KeystoreCipher("other-test-key")).key())
    }
}
