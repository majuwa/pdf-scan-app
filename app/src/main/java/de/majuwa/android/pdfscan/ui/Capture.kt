package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.FIRST_SCAN_ID
import de.majuwa.android.pdfscan.draft.ScanLibrary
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

/**
 * Gives the result of the camera app to the scan that it was asked for, whatever scan is shown by
 * now. Without [scanId] it was asked before there were several scans. Returns the session with its
 * result, or null when there can be no such scan.
 */
suspend fun ScanLibrary.captureFinished(
    scanId: String?,
    success: Boolean,
    photo: String?,
    shotOf: String?,
): Pair<ScanSession, CaptureResult>? {
    val session = session(scanId ?: FIRST_SCAN_ID) ?: return null
    session.load()
    return session to session.captureFinished(success, photo, shotOf)
}

private suspend fun ScanSession.giveUp(file: File): Boolean {
    // Before anything that suspends: a cancelled caller must not keep the lock.
    releaseCapture(file.name)
    captureFinished(false, file.name)
    return false
}
