package de.majuwa.android.pdfscan.ui

import androidx.lifecycle.SavedStateHandle
import de.majuwa.android.pdfscan.draft.FIRST_SCAN_ID

private const val PICK_SHOT_KEY = "pickShot"
private const val PICK_SCAN_KEY = "pickScan"

/**
 * What the photo picker was opened for. It is read, not used up: two pickers can stack up, and the
 * second result belongs to the same place as the first. Each request replaces what is kept.
 */
class PickTarget(
    private val saved: SavedStateHandle,
) {
    fun prepare(
        shotOf: String?,
        scanId: String?,
    ) {
        // A request for new pages leaves the shot page: only a shot request's result reads it.
        if (shotOf != null) saved[PICK_SHOT_KEY] = shotOf
        saved[PICK_SCAN_KEY] = scanId
    }

    val shotPage: String? get() = saved[PICK_SHOT_KEY]

    /** Without one the picker was opened before there were several scans. */
    val scanId: String get() = saved[PICK_SCAN_KEY] ?: FIRST_SCAN_ID
}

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
