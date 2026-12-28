package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.ScanSession
import java.io.File

/**
 * Prepares a capture and opens the camera app with [launch]. False when the device has no camera
 * app; nothing is pending then. [owner] is who waits for the camera.
 */
suspend fun ScanSession.capture(
    owner: Any = this,
    launch: (File) -> Unit,
): Boolean {
    val file = prepareCapture(owner) ?: return true
    return try {
        launch(file)
        true
    } catch (ignored: ActivityNotFoundException) {
        // Before anything that suspends: a cancelled caller must not keep the lock.
        releaseCapture(file.name)
        captureFinished(false, file.name)
        false
    }
}
