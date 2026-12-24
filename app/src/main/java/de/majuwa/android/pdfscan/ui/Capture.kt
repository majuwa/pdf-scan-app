package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.ScanSession
import java.io.File

/**
 * Prepares a capture and opens the camera app with [launch]. False when the device has no camera
 * app; nothing is pending then.
 */
suspend fun ScanSession.capture(launch: (File) -> Unit): Boolean {
    val file = prepareCapture() ?: return true
    return try {
        launch(file)
        true
    } catch (ignored: ActivityNotFoundException) {
        captureFinished(false)
        false
    }
}
