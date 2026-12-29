package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.text.PageReading
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
import java.util.concurrent.atomic.AtomicReference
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
 * Looks for the outline of a photo with [suggest], for at most [timeout]. The work cannot be stopped
 * at every point, so nobody waits for it after that.
 */
private class OutlineSearch(
    private val suggest: suspend (File) -> Quad?,
    private val timeout: Duration,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    suspend fun find(file: File): Quad? {
        val search = scope.async { suggest(file) }
        return try {
            withTimeoutOrNull(timeout) { search.await() }?.takeIf(Quad::isValid)
        } finally {
            search.cancel()
        }
    }
}

/** Copies the source into the photo [name]; false when it cannot be opened. */
private fun DraftStore.copy(
    source: () -> InputStream?,
    name: String,
): Boolean {
    val input = source() ?: return false
    input.use { writePhoto(name, it) }
    return true
}

private fun ScanState.draftOrNull(): Draft? = (this as? ScanState.Ready)?.draft

private fun Draft?.uses(photo: String): Boolean = this?.pages.orEmpty().any { it.photo == photo }

/**
 * The current scan and every change to it. A change is visible in [state] only after it was stored,
 * and photo files are deleted only after that. All calls wait for [load]. One instance serves every
 * activity of the process, so that no two copies of the scan overwrite each other.
 * Functions that store throw [IOException] when that fails; the scan then stays as it was.
 */
class ScanSession(
    private val store: DraftStore,
    private val isPhoto: (File) -> Boolean,
    // One thread at a time, and no change suspends, so changes cannot interleave.
    private val lane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val newName: () -> String = { "photo-${UUID.randomUUID()}" },
    private val loadTimeout: Duration = 60.seconds,
    // The outline that a new photo shows, or null.
    suggest: suspend (File) -> Quad? = { null },
    suggestTimeout: Duration = 10.seconds,
) {
    private val outlines = OutlineSearch(suggest, suggestTimeout)
    private val mutableState = MutableStateFlow<ScanState>(ScanState.Loading)
    private val loaded = CompletableDeferred<Unit>()

    /** Who waits for the camera, and for which file. */
    private class OpenCapture(
        val owner: Any,
        val file: String,
    )

    // Not stored: after the process was stopped, a new capture must be possible.
    private val capturing = AtomicReference<OpenCapture?>()

    // The pending photo of an owner that is gone can still come back, so it is not deleted.
    private val abandoned = AtomicBoolean()

    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    fun photoFile(name: String): File = store.photoFile(name)

    /**
     * Reads the stored scan. Only the first call does: a later one would delete a photo that is just
     * being written.
     */
    suspend fun load() {
        withContext(lane) {
            if (loaded.isCompleted) return@withContext
            mutableState.value =
                when (val result = store.load()) {
                    is LoadResult.Loaded -> ScanState.Ready(result.draft)
                    LoadResult.NoFile -> ScanState.Ready(Draft())
                    LoadResult.Unreadable -> ScanState.Unreadable
                }
            // Its owner was in an earlier process, but its result can still arrive.
            abandoned.set(mutableState.value.draftOrNull()?.pendingCapture != null)
            loaded.complete(Unit)
        }
    }

    /** The scan, or null when it cannot be read. */
    suspend fun draft(): Draft? {
        withTimeoutOrNull(loadTimeout) { loaded.await() } ?: throw IOException("The scan was not loaded in time")
        return mutableState.value.draftOrNull()
    }

    suspend fun edit(change: (Draft) -> Draft) {
        onScan { commit(change(it)) }
    }

    /**
     * Removes the page [id] from the stored scan and then the copy of its photo, unless another
     * page uses it.
     */
    suspend fun delete(id: String) {
        onScan {
            val page = it.pages.firstOrNull { page -> page.id == id } ?: return@onScan
            commit(it.delete(id))
            store.deleteReading(id)
            if (!mutableState.value.draftOrNull().uses(page.photo)) remove(page.photo)
        }
    }

    /** The stored reading of [page] as it is rendered in [format], or null. */
    suspend fun reading(
        page: Page,
        format: PageFormat,
    ): PageReading? = onScan { store.readReading(page.id)?.takeIf { it.renderKey == page.renderKey(format) } }

    /**
     * Stores [reading] for the page [id], unless that page is gone or is rendered differently by
     * now.
     */
    suspend fun storeReading(
        id: String,
        reading: PageReading,
    ) {
        onScan { draft ->
            val page = draft.pages.firstOrNull { it.id == id }
            if (page?.renderKey(draft.format) == reading.renderKey) store.writeReading(id, reading)
        }
    }

    /**
     * Makes two pages of [page], its left and right half. Both use its photo. Nothing happens when
     * the stored page is no longer the one that the user saw.
     */
    suspend fun split(page: Page) {
        edit { if (page in it.pages) it.split(page.id, "page-${newName()}") else it }
    }

    /**
     * Looks for the outline of the page [id] and sets it, unless the page has another than the
     * default one by then.
     */
    suspend fun suggestOutline(id: String) {
        fun Draft.untouched() = pages.firstOrNull { it.id == id && it.outline == Quad.DEFAULT }
        val page = draft()?.untouched() ?: return
        val found = outlines.find(photoFile(page.photo)) ?: return
        onScan { draft ->
            if (draft.untouched() != null) commit(draft.update(id) { it.copy(outline = found) })
        }
    }

    suspend fun newScan() {
        withTimeoutOrNull(loadTimeout) { loaded.await() } ?: throw IOException("The scan was not loaded in time")
        withContext(lane) { mutableState.value = ScanState.Ready(store.newScan()) }
    }

    /**
     * Stores the name of the next camera photo and returns the file for it, or null when no page
     * can be added or an [owner] still waits for the camera. Every capture gets a new name, and a
     * capture that never came back is replaced.
     */
    suspend fun prepareCapture(owner: Any = this): File? {
        val name = "${newName()}.jpg"
        val capture = OpenCapture(owner, name)
        if (!capturing.compareAndSet(null, capture)) return null
        var file: File? = null
        try {
            file =
                onScan {
                    commit(it.copy(pendingCapture = name))
                    if (!abandoned.getAndSet(false)) it.pendingCapture?.let(::remove)
                    photoFile(name)
                }
        } finally {
            if (file == null) capturing.compareAndSet(capture, null)
        }
        return file
    }

    /**
     * [owner] is gone, so another capture may replace its open one. A result that still arrives, as
     * in a recreated activity, adds its page all the same.
     */
    fun abandonCapture(owner: Any) {
        val open = capturing.get()
        if (open?.owner === owner && capturing.compareAndSet(open, null)) abandoned.set(true)
    }

    /** Frees the lock of the capture of the file [name], and of no other. Null stands for any. */
    fun releaseCapture(name: String?) {
        capturing.updateAndGet { open -> open?.takeUnless { name == null || it.file == name } }
    }

    /**
     * Ends a capture. [success] is what the camera app reported. [photo] is the name of the file that
     * it was asked for, which may have been replaced since; null means the pending one.
     */
    suspend fun captureFinished(
        success: Boolean,
        photo: String? = null,
    ): CaptureResult =
        onScan {
            val pending = it.pendingCapture
            val name = photo ?: pending
            // The result of a replaced capture leaves the newer one open.
            releaseCapture(name)
            // The name comes from saved state, and a result can be delivered twice.
            if (name == null || !isPlainName(name) ||
                mutableState.value.draftOrNull().uses(name)
            ) {
                return@onScan CaptureResult.Nothing
            }
            val done = if (name == pending) it.copy(pendingCapture = null) else it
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
        try {
            if (store.copy(source, name) && isPhoto(photoFile(name))) {
                // A new scan from another activity may have removed the file meanwhile.
                edit { if (photoFile(name).exists()) it.add(Page(name)) else it }
                // After the page is stored, so that it survives whatever happens here.
                suggestOutline(name)
            }
        } catch (ignored: IOException) {
            // Counted as not added.
        } catch (ignored: SecurityException) {
            // The temporary read access of the picker is gone.
        } finally {
            // Also when cancelled. The page may be stored by then.
            if (!mutableState.value.draftOrNull().uses(name)) remove(name)
        }
        return mutableState.value.draftOrNull().uses(name)
    }

    private suspend fun <T> onScan(block: (Draft) -> T): T? {
        draft() ?: return null
        return withContext(lane) { mutableState.value.draftOrNull()?.let(block) }
    }

    private fun commit(draft: Draft) {
        store.save(draft)
        mutableState.value = ScanState.Ready(draft)
    }

    // A file that stays behind is removed after the next load.
    private fun remove(name: String) {
        photoFile(name).delete()
    }
}
