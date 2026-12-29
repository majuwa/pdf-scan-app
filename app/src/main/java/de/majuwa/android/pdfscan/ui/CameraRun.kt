package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.camera.PhotoFailedException
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.ScanSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The state of the camera screen that outlives it, and the photos taken there. [session] is the
 * scan that is open, [owner] is who waits for the camera, [isShown] whether the camera screen is
 * still there, [stored] what to do with the result of a photo; what was added is only opened from a
 * screen that is still there.
 */
class CameraRun(
    private val scope: CoroutineScope,
    private val session: () -> ScanSession?,
    private val owner: Any,
    private val isShown: () -> Boolean,
    private val stored: (ScanSession, CaptureResult, open: Boolean) -> Unit,
    private val report: (Message) -> Unit,
    private val timeout: Duration = 30.seconds,
) {
    private val mutableAccess = MutableStateFlow(CameraAccess.DENIED)
    private val mutableBusy = MutableStateFlow(false)

    val access: StateFlow<CameraAccess> = mutableAccess.asStateFlow()

    /** While a photo is taken and stored. */
    val busy: StateFlow<Boolean> = mutableBusy.asStateFlow()

    fun checked(granted: Boolean) {
        mutableAccess.value = accessAfterCheck(mutableAccess.value, granted)
    }

    fun answered(
        granted: Boolean,
        rationale: Boolean,
    ) {
        mutableAccess.value = accessAfterRequest(granted, rationale)
    }

    /**
     * Adds a page, or with [shotOf] a shot of that page, with the photo that [take] writes into the
     * given file. Ignored while the last one is not stored yet. [take] throws
     * [PhotoFailedException] when the camera fails.
     */
    fun shoot(
        shotOf: String? = null,
        take: suspend (File) -> Unit,
    ) {
        // Read once: the photo belongs to the scan that is open now.
        val scan = session() ?: return
        if (!mutableBusy.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                capture(scan, shotOf, take)
            } catch (ignored: IOException) {
                report(Message.SaveFailed)
            } finally {
                mutableBusy.value = false
            }
        }
    }

    private suspend fun capture(
        session: ScanSession,
        shotOf: String?,
        take: suspend (File) -> Unit,
    ) {
        val file = session.prepareCapture(owner) ?: return
        try {
            val taken = write(file, take)
            val result = session.captureFinished(taken, file.name, shotOf)
            val shown = isShown()
            stored(session, result, shown)
            // Also when the camera screen is gone: the photo would vanish without a word.
            if (!taken) report(Message.CaptureFailed)
        } finally {
            // Also when cancelled, so that the next capture is not refused.
            session.releaseCapture(file.name)
        }
    }

    private suspend fun write(
        file: File,
        take: suspend (File) -> Unit,
    ): Boolean =
        try {
            withTimeoutOrNull(timeout) { take(file) } != null
        } catch (ignored: PhotoFailedException) {
            false
        }
}
