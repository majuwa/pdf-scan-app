package de.majuwa.android.pdfscan.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

internal class MemoryPreferences : Preferences {
    val values = mutableMapOf<String, String>()

    override fun get(name: String) = values[name]

    override fun put(
        name: String,
        value: String?,
    ) {
        if (value == null) values.remove(name) else values[name] = value
    }
}

internal class ReversingCipher : SecretCipher {
    var broken = false

    override fun encrypt(plain: ByteArray) = plain.reversedArray()

    override fun decrypt(encrypted: ByteArray): ByteArray {
        if (broken) throw GeneralSecurityException()
        return encrypted.reversedArray()
    }
}

class ModelSettingsTest {
    private val preferences = MemoryPreferences()
    private val cipher = ReversingCipher()
    private val settings = ModelSettings(preferences, cipher)

    @Test
    fun `the key is stored only encrypted`() {
        assertNull(settings.key())

        assertTrue(settings.saveKey("  sk-or-abc \n"))

        assertEquals("sk-or-abc", settings.key())
        assertFalse(preferences.values.values.any { "sk-or" in it })
    }

    @Test
    fun `what a header cannot hold is refused`() {
        listOf("", "  ", "two words", "line\nbreak", "umläut").forEach { assertFalse(it, settings.saveKey(it)) }
        assertNull(settings.key())
    }

    @Test
    fun `a key that cannot be decrypted counts as none`() {
        settings.saveKey("sk")
        cipher.broken = true
        assertNull(settings.key())
        preferences.values["key"] = "%%%"
        assertNull(settings.key())
    }

    @Test
    fun `removing the key takes the consent with it`() {
        settings.saveKey("sk")
        settings.consented = true
        settings.strict = true

        settings.removeKey()

        assertNull(settings.key())
        assertFalse(settings.consented)
        assertTrue(settings.strict)
    }

    @Test
    fun `models fall back to the defaults`() {
        assertEquals(Models(), settings.models)

        settings.models = Models(" own/model ", "", DEFAULT_OPUS)

        assertEquals(Models("own/model", DEFAULT_SONNET, DEFAULT_OPUS), settings.models)
        assertEquals(setOf("haiku"), preferences.values.keys)
    }
}
