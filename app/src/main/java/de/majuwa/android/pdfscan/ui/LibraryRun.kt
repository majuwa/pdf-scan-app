package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.ScanLibrary
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.draft.ScanSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

/** The scan that an activity shows. */
class OpenedScan(
    val id: String,
    val session: ScanSession,
)

/**
 * Which scan one activity shows, and the list of all scans. [shown] and [show] are the screen,
 * [remember] keeps the id of the open scan for a restart of the activity. Used from the main thread.
 */
class LibraryRun(
    private val scope: CoroutineScope,
    private val library: ScanLibrary,
    private val shown: () -> Screen,
    private val show: (Screen) -> Unit,
    private val report: (Message) -> Unit,
    private val cancelReading: (String) -> Unit,
    private val remember: (String) -> Unit,
) {
    private val mutableCurrent = MutableStateFlow<OpenedScan?>(null)
    private val mutableScan = MutableStateFlow<ScanState>(ScanState.Loading)
    private val mutableScans = MutableStateFlow<List<ScanSummary>>(emptyList())
    private var opening: Job? = null
    private var following: Job? = null

    /** Changes together with [scan]. */
    val current: StateFlow<OpenedScan?> = mutableCurrent.asStateFlow()

    /** The state of the open scan. */
    val scan: StateFlow<ScanState> = mutableScan.asStateFlow()

    val scans: StateFlow<List<ScanSummary>> = mutableScans.asStateFlow()

    /** Opens the scan [saved] when it is still there, else the start scan. The screen stays. */
    fun restore(saved: String?) {
        opening =
            scope.launch {
                try {
                    val kept = saved?.takeIf { id -> library.list().any { it.id == id } }
                    // Deleted in this moment by another activity: the list shows what is left.
                    if (!adopt(kept ?: library.startId())) show(Screen.Library)
                } catch (ignored: IOException) {
                    // Not even an empty scan could be made; the list offers to try again.
                    report(Message.SaveFailed)
                    show(Screen.Library)
                }
            }
    }

    fun open(id: String) {
        replaceOpening { id }
    }

    fun newScan() {
        replaceOpening { library.create() }
    }

    fun refresh() {
        scope.launch { mutableScans.value = library.list() }
    }

    fun rename(
        id: String,
        name: String,
    ) {
        changeList { library.rename(id, name) }
    }

    fun delete(id: String) {
        changeList {
            // Before the delete, so that nothing more of the scan is sent.
            cancelReading(id)
            library.delete(id)
        }
    }

    /** The open scan, as soon as there is one. */
    suspend fun awaitCurrent(): OpenedScan = current.filterNotNull().first()

    /** The open scan was deleted, through this activity or another one. */
    private fun gone() {
        if (shown() == Screen.Library) {
            refresh()
        } else {
            show(Screen.Library)
            report(Message.ScanDeleted)
        }
    }

    private fun replaceOpening(id: suspend () -> String) {
        opening?.cancel()
        opening =
            scope.launch {
                try {
                    if (adopt(id())) {
                        show(Screen.Pages)
                    } else {
                        report(Message.ScanDeleted)
                        refresh()
                    }
                } catch (ignored: IOException) {
                    report(Message.SaveFailed)
                }
            }
    }

    private fun changeList(change: suspend () -> Unit) {
        scope.launch {
            try {
                change()
            } catch (ignored: IOException) {
                report(Message.SaveFailed)
            }
            refresh()
        }
    }

    /** Makes the scan [id] the open one; false when it is not there any more. */
    private suspend fun adopt(id: String): Boolean {
        val session = library.session(id) ?: return false
        session.load()
        if (session.state.value == ScanState.Deleted) return false
        following?.cancel()
        mutableCurrent.value = OpenedScan(id, session)
        mutableScan.value = session.state.value
        remember(id)
        following =
            scope.launch {
                session.state.collect {
                    mutableScan.value = it
                    if (it == ScanState.Deleted) gone()
                }
            }
        library.opened(id)
        // Another activity can have deleted it while this waited; then it is not shown.
        return session.state.value != ScanState.Deleted
    }
}
