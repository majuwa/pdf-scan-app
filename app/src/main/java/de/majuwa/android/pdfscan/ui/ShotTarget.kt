package de.majuwa.android.pdfscan.ui

/**
 * The page that another screen was asked a photo for, or null for a new page. It is kept with
 * [write], so that the result finds its page after the app was stopped.
 */
class ShotTarget(
    private val read: () -> String?,
    private val write: (String?) -> Unit,
) {
    fun keep(page: String?) = write(page)

    /** The kept page, which is then forgotten: a result belongs to one request. */
    fun take(): String? = read().also { write(null) }

    fun current(): String? = read()
}
