package de.majuwa.android.pdfscan.settings

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Base64

const val DEFAULT_HAIKU = "anthropic/claude-haiku-5.5"
const val DEFAULT_SONNET = "anthropic/claude-sonnet-5.6"
const val DEFAULT_OPUS = "anthropic/claude-opus-5.6"

private const val KEY = "key"
private const val CONSENT = "consent"
private const val STRICT = "strict"
private const val HAIKU = "haiku"
private const val SONNET = "sonnet"
private const val OPUS = "opus"
private const val TRUE = "true"

/** A small persistent store of texts. */
interface Preferences {
    fun get(name: String): String?

    /** Stores [value] under [name], or removes it. */
    fun put(
        name: String,
        value: String?,
    )
}

/** Encrypts with a key that never leaves the device. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray

    fun decrypt(encrypted: ByteArray): ByteArray
}

/** The model IDs for the two first readings and the two stronger ones. */
data class Models(
    val haiku: String = DEFAULT_HAIKU,
    val sonnet: String = DEFAULT_SONNET,
    val opus: String = DEFAULT_OPUS,
)

/** A key is one word of printable ASCII; anything else would be quoted in the error of a header. */
fun isPlausibleKey(key: String): Boolean = key.isNotEmpty() && key.all { it in '!'..'~' }

/** The settings of the reading with a model. The API key is stored only encrypted. */
class ModelSettings(
    private val preferences: Preferences,
    private val cipher: SecretCipher,
) {
    /** The stored key, or null when there is none or it cannot be decrypted any more. */
    fun key(): String? {
        val stored = preferences.get(KEY) ?: return null
        return try {
            cipher.decrypt(Base64.getDecoder().decode(stored)).decodeToString().takeIf(::isPlausibleKey)
        } catch (ignored: GeneralSecurityException) {
            null
        } catch (ignored: ProviderException) {
            null
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    /** Stores [key]; false when it does not look like a key or cannot be stored. */
    fun saveKey(key: String): Boolean {
        val trimmed = key.trim()
        if (!isPlausibleKey(trimmed)) return false
        return try {
            preferences.put(KEY, Base64.getEncoder().encodeToString(cipher.encrypt(trimmed.encodeToByteArray())))
            true
        } catch (ignored: GeneralSecurityException) {
            false
        } catch (ignored: ProviderException) {
            false
        } catch (ignored: IOException) {
            false
        }
    }

    /** Removes the key and the consent that was given for it. */
    fun removeKey() {
        preferences.put(KEY, null)
        preferences.put(CONSENT, null)
    }

    /** Whether the user agreed to uploading. */
    var consented: Boolean
        get() = preferences.get(CONSENT) == TRUE
        set(value) = preferences.put(CONSENT, TRUE.takeIf { value })

    /** Demand zero data retention and leave Opus out. */
    var strict: Boolean
        get() = preferences.get(STRICT) == TRUE
        set(value) = preferences.put(STRICT, TRUE.takeIf { value })

    /** A blank ID stands for the default one. */
    var models: Models
        get() =
            Models(
                preferences.get(HAIKU) ?: DEFAULT_HAIKU,
                preferences.get(SONNET) ?: DEFAULT_SONNET,
                preferences.get(OPUS) ?: DEFAULT_OPUS,
            )
        set(value) {
            fun put(
                name: String,
                id: String,
                default: String,
            ) = preferences.put(name, id.trim().takeUnless { it.isEmpty() || it == default })
            put(HAIKU, value.haiku, DEFAULT_HAIKU)
            put(SONNET, value.sonnet, DEFAULT_SONNET)
            put(OPUS, value.opus, DEFAULT_OPUS)
        }
}
