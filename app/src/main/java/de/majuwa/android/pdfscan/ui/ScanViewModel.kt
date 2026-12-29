package de.majuwa.android.pdfscan.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.FIRST_SCAN_ID
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.render.DocumentTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** The saved name of the photo that the camera app of this activity was asked to take. */
private const val CAPTURE_KEY = "capture"

/** The saved page that the photo of the camera app is a shot of. */
private const val CAPTURE_SHOT_KEY = "captureShot"

/** The saved page that the picked photos are shots of. */
private const val PICK_SHOT_KEY = "pickShot"

/** Whether the export that waits for its location is to be searchable. */
private const val TEXT_KEY = "text"

/** The saved id of the open scan. */
private const val SCAN_KEY = "scan"

/** The saved scans that the camera app, the photo picker and the file dialog were opened for. */
private const val CAPTURE_SCAN_KEY = "captureScan"
private const val PICK_SCAN_KEY = "pickScan"
private const val EXPORT_SCAN_KEY = "exportScan"

/** The two views of the page editor. */
enum class EditorView { OUTLINE, RESULT }

sealed interface Screen {
    data object Pages : Screen

    /** The list of all scans. */
    data object Library : Screen

    data object Report : Screen

    /** The camera of the app. [shotOf] is the page that gets another shot, or null for a new page. */
    data class Camera(
        val shotOf: String? = null,
    ) : Screen

    /** Back leads to the report when the page was opened there. */
    data class Editor(
        val page: String,
        val view: EditorView = EditorView.OUTLINE,
        val fromReport: Boolean = false,
    ) : Screen
}

/** Something to tell the user once. */
sealed interface Message {
    data object PhotoUnreadable : Message

    data object NoCamera : Message

    data object CaptureFailed : Message

    data object NoPicker : Message

    data object SaveFailed : Message

    data object Exported : Message

    data object ExportFailed : Message

    data object ExportCancelled : Message

    data object ScanDeleted : Message

    data class ImportFailed(
        val count: Int,
    ) : Message
}

class ScanViewModel(
    application: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(application) {
    private val shared = SharedScan.of(application)

    private val mutableScreen = MutableStateFlow<Screen>(Screen.Pages)
    private val mutableMessage = MutableStateFlow<Message?>(null)
    private val mutableImporting = MutableStateFlow(false)

    private val reportRun = ReportRun(viewModelScope)
    private val captureShot = shotTarget(CAPTURE_SHOT_KEY)
    private val pickShot = shotTarget(PICK_SHOT_KEY)

    val library =
        LibraryRun(
            viewModelScope,
            shared.library,
            shown = { screen.value },
            show = ::show,
            report = ::report,
            cancelReading = { shared.reading.cancel(it) },
            remember = { saved[SCAN_KEY] = it },
        )
    val exporting = ExportRun(viewModelScope, ::report)
    val camera =
        CameraRun(
            viewModelScope,
            session = { library.current.value?.session },
            owner = this,
            isShown = { screen.value is Screen.Camera },
            stored = ::captured,
            report = ::report,
        )

    /** What belongs to the scan with an id. */
    val opened: (String) -> OpenScan? = shared::scan
    val reading: ReadingRun = shared.reading
    val models: SettingsState = shared.models
    val scan: StateFlow<ScanState> = library.scan
    val reportState: StateFlow<ReportState> = reportRun.state
    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()
    val message: StateFlow<Message?> = mutableMessage.asStateFlow()
    val importing: StateFlow<Boolean> = mutableImporting.asStateFlow()

    init {
        library.restore(saved[SCAN_KEY])
        // A finished reading changes what the report says.
        viewModelScope.launch {
            reading.status.collect {
                val own = it.scanId == library.current.value?.id
                if (own && it.state.ended && screen.value == Screen.Report) startReport()
            }
        }
    }

    private fun shotTarget(key: String) = ShotTarget({ saved.get<String>(key) }) { saved[key] = it }

    /** The report is made while it is shown, and again each time it is shown. */
    fun show(screen: Screen) {
        val before = mutableScreen.value
        mutableScreen.value = screen
        if (screen != Screen.Report) {
            // What the question named may not hold any more when the user comes back.
            reading.decline()
            reportRun.stop()
        } else if (before != Screen.Report) {
            startReport()
        }
        if (screen == Screen.Library) library.refresh()
    }

    private fun startReport() {
        val open = library.current.value ?: return
        val reports = shared.scan(open.id)?.reports ?: return
        reportRun.start(open.session.state, reports)
    }

    fun report(message: Message) {
        mutableMessage.value = message
    }

    fun messageShown() {
        mutableMessage.value = null
    }

    fun change(block: suspend ScanSession.() -> Unit) {
        val session = library.current.value?.session ?: return
        viewModelScope.launch { saving { session.block() } }
    }

    /**
     * Starts a capture unless one is still open; [launch] opens the camera app for the file. With
     * [shotOf] the photo becomes a shot of that page.
     */
    suspend fun takePhoto(
        shotOf: String?,
        launch: (File) -> Unit,
    ) {
        val open = library.current.value ?: return
        val started =
            saving {
                open.session.capture(this) {
                    saved[CAPTURE_KEY] = it.name
                    saved[CAPTURE_SCAN_KEY] = open.id
                    captureShot.keep(shotOf)
                    launch(it)
                }
            }
        if (started == false) report(Message.NoCamera)
    }

    override fun onCleared() {
        shared.library.abandonCaptures(this)
    }

    fun captureFinished(success: Boolean) {
        val photo = saved.get<String>(CAPTURE_KEY)
        val scanId = saved.get<String>(CAPTURE_SCAN_KEY)
        val shotOf = captureShot.current()
        viewModelScope.launch {
            val finished = saving { shared.library.captureFinished(scanId, success, photo, shotOf) }
            // Kept until here; a capture that started meanwhile has stored its own name.
            if (saved.get<String>(CAPTURE_KEY) == photo) {
                saved.remove<String>(CAPTURE_KEY)
                saved.remove<String>(CAPTURE_SCAN_KEY)
            }
            finished?.let { (session, result) -> captured(session, result, open = true) }
        }
    }

    /**
     * What both ways of taking a photo do with its result. [open] shows the editor of the page, if
     * the scan of [session] is still the open one.
     */
    private fun captured(
        session: ScanSession,
        result: CaptureResult,
        open: Boolean,
    ) {
        val editor =
            when (result) {
                is CaptureResult.Added -> {
                    viewModelScope.launch { saving { session.suggestOutline(result.photo) } }
                    Screen.Editor(result.photo)
                }

                is CaptureResult.ShotAdded -> {
                    viewModelScope.launch { saving { session.suggestOutline(result.page, result.photo) } }
                    Screen.Editor(result.page, EditorView.RESULT)
                }

                CaptureResult.Unreadable -> {
                    report(Message.PhotoUnreadable)
                    null
                }

                CaptureResult.Nothing -> {
                    null
                }
            }
        if (open && editor != null) {
            viewModelScope.launch { if (library.awaitCurrent().session === session) show(editor) }
        }
    }

    /**
     * Says that photos are about to be picked: for new pages of the open scan, or as shots of
     * [shotOf].
     */
    fun prepareImport(shotOf: String?) {
        pickShot.keep(shotOf)
        saved[PICK_SCAN_KEY] = library.current.value?.id
    }

    fun importShots(uris: List<Uri>) {
        val page = pickShot.take() ?: return
        import(uris, page)
    }

    fun importPhotos(uris: List<Uri>) = import(uris, shotOf = null)

    private fun import(
        uris: List<Uri>,
        shotOf: String?,
    ) {
        if (uris.isEmpty()) return
        // Saved, because the result can arrive before the scan is open again.
        val scanId = saved.remove<String>(PICK_SCAN_KEY) ?: FIRST_SCAN_ID
        val session = shared.library.session(scanId) ?: return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            mutableImporting.value = true
            try {
                val failed =
                    saving {
                        session.load()
                        session.import(uris.map { { resolver.openInputStream(it) } }, shotOf)
                    }
                if (failed != null && failed > 0) report(Message.ImportFailed(failed))
                // The merge is to be seen.
                val editor = screen.value as? Screen.Editor
                if (shotOf != null && editor?.page == shotOf) show(editor.copy(view = EditorView.RESULT))
            } finally {
                mutableImporting.value = false
            }
        }
    }

    /** Says how to export the open scan to the location that the user is about to choose. */
    fun prepareExport(withText: Boolean) {
        saved[TEXT_KEY] = withText
        saved[EXPORT_SCAN_KEY] = library.current.value?.id
        exporting.unreadPageShown()
    }

    fun export(uri: Uri) {
        val open = shared.scan(saved.get<String>(EXPORT_SCAN_KEY) ?: FIRST_SCAN_ID) ?: return
        val target = DocumentTarget(getApplication<Application>().contentResolver, uri)
        exporting.start(open.session, open.exporter, target, saved.get<Boolean>(TEXT_KEY) ?: true)
    }

    private suspend fun <T> saving(block: suspend () -> T): T? =
        try {
            block()
        } catch (ignored: IOException) {
            report(Message.SaveFailed)
            null
        }
}
