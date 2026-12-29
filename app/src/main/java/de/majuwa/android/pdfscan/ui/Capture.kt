package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.ScanSession
import java.io.File

/**
 * Prepares a capture and opens the camera app with [launch]. False when the camera app cannot be
 * opened; nothing is pending then. [owner] is who waits for the camera.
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
        giveUp(file)
    } catch (ignored: SecurityException) {
        // The camera permission was withdrawn after the app looked at it.
        giveUp(file)
    }
}

private suspend fun ScanSession.giveUp(file: File): Boolean {
    // Before anything that suspends: a cancelled caller must not keep the lock.
    releaseCapture(file.name)
    captureFinished(false, file.name)
    return false
}
