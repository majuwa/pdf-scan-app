package de.majuwa.android.pdfscan.draft

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What the app knows about the current scan. */
sealed interface ScanState {
    data object Loading : ScanState

    /** The stored scan cannot be read. Only a new scan is possible. */
    data object Unreadable : ScanState

    data class Ready(
        val draft: Draft,
    ) : ScanState
}

/** What became of a photo that the camera app was asked to take. */
sealed interface CaptureResult {
    data class Added(
        val photo: String,
    ) : CaptureResult

    /** The camera app reported success, but the file is not a readable image. */
    data object Unreadable : CaptureResult

    /** Cancelled, or no capture was pending. */
    data object Nothing : CaptureResult
}

/**
 * The current scan and every change to it. A change is visible in [state] only after it was stored,
 * and photo files are deleted only after that. All calls wait for [load].
 * Functions that store throw [IOException] when that fails; the scan then stays as it was.
 */
class ScanSession(
    private val store: DraftStore,
    private val isPhoto: (File) -> Boolean,
    // One thread at a time, and no change suspends, so changes cannot interleave.
    private val lane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val newName: () -> String = { "photo-${UUID.randomUUID()}" },
    private val loadTimeout: Duration = 60.seconds,
) {
    private val mutableState = MutableStateFlow<ScanState>(ScanState.Loading)
    private val loaded = CompletableDeferred<Unit>()

    // Not stored: after the process was stopped, a new capture must be possible.
    private val capturing = AtomicBoolean()

    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    fun photoFile(name: String): File = store.photoFile(name)

    suspend fun load() {
        withContext(lane) {
            mutableState.value =
                when (val result = store.load()) {
                    is LoadResult.Loaded -> ScanState.Ready(result.draft)
                    LoadResult.NoFile -> ScanState.Ready(Draft())
                    LoadResult.Unreadable -> ScanState.Unreadable
                }
        }
        loaded.complete(Unit)
    }

    /** The scan, or null when it cannot be read. */
    suspend fun draft(): Draft? {
        withTimeoutOrNull(loadTimeout) { loaded.await() } ?: throw IOException("The scan was not loaded in time")
        return current()
    }

    suspend fun edit(change: (Draft) -> Draft) {
        onScan { commit(change(it)) }
    }

    /** Removes the page from the stored scan and then the copy of its photo. */
    suspend fun delete(photo: String) {
        onScan {
            if (it.pages.none { page -> page.photo == photo }) return@onScan
            commit(it.delete(photo))
            remove(photo)
        }
    }

    suspend fun newScan() {
        withTimeoutOrNull(loadTimeout) { loaded.await() } ?: throw IOException("The scan was not loaded in time")
        withContext(lane) { mutableState.value = ScanState.Ready(store.newScan()) }
    }

    /**
     * Stores the name of the next camera photo and returns the file for it, or null when no page
     * can be added or a capture of this process has not come back yet. Every capture gets a new
     * name, and a capture that never came back is replaced.
     */
    suspend fun prepareCapture(): File? {
        if (!capturing.compareAndSet(false, true)) return null
        var file: File? = null
        try {
            file =
                onScan {
                    val name = "${newName()}.jpg"
                    commit(it.copy(pendingCapture = name))
                    it.pendingCapture?.let(::remove)
                    photoFile(name)
                }
        } finally {
            if (file == null) capturing.set(false)
        }
        return file
    }

    /** Ends the pending capture. [success] is what the camera app reported. */
    suspend fun captureFinished(success: Boolean): CaptureResult {
        capturing.set(false)
        return onScan {
            val name = it.pendingCapture ?: return@onScan CaptureResult.Nothing
            val done = it.copy(pendingCapture = null)
            val usable = success && photoFile(name).length() > 0 && isPhoto(photoFile(name))
            if (usable) {
                commit(done.add(Page(name)))
                CaptureResult.Added(name)
            } else {
                commit(done)
                remove(name)
                if (success) CaptureResult.Unreadable else CaptureResult.Nothing
            }
        } ?: CaptureResult.Nothing
    }

    /**
     * Copies each source into the scan and appends it as a page, in the given order.
     * Returns how many could not be added.
     */
    suspend fun import(sources: List<() -> InputStream?>): Int {
        if (draft() == null) return 0
        return withContext(Dispatchers.IO) {
            var failed = 0
            for (source in sources) {
                ensureActive()
                if (!importOne(source)) failed++
            }
            failed
        }
    }

    private suspend fun importOne(source: () -> InputStream?): Boolean {
        val name = newName()
        val added =
            try {
                val copied = copy(source, name) && isPhoto(photoFile(name))
                if (copied) edit { it.add(Page(name)) }
                copied
            } catch (ignored: IOException) {
                false
            } catch (ignored: SecurityException) {
                // The temporary read access of the picker is gone.
                false
            }
        if (!added) remove(name)
        return added
    }

    private fun copy(
        source: () -> InputStream?,
        name: String,
    ): Boolean {
        val input = source() ?: return false
        input.use { store.writePhoto(name, it) }
        return true
    }

    private suspend fun <T> onScan(block: (Draft) -> T): T? {
        draft() ?: return null
        return withContext(lane) { current()?.let(block) }
    }

    private fun current(): Draft? = (mutableState.value as? ScanState.Ready)?.draft

    private fun commit(draft: Draft) {
        store.save(draft)
        mutableState.value = ScanState.Ready(draft)
    }

    // A file that stays behind is removed after the next load.
    private fun remove(name: String) {
        photoFile(name).delete()
    }
}
