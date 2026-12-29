package de.majuwa.android.pdfscan.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.DraftStore
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.draft.reading
import de.majuwa.android.pdfscan.draft.storeReading
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.llm.OpenRouter
import de.majuwa.android.pdfscan.llm.ReadingJob
import de.majuwa.android.pdfscan.llm.UrlTransport
import de.majuwa.android.pdfscan.render.DocumentTarget
import de.majuwa.android.pdfscan.render.MlKitOcrEngine
import de.majuwa.android.pdfscan.render.PageRenderer
import de.majuwa.android.pdfscan.render.PdfExporter
import de.majuwa.android.pdfscan.render.PhotoDecoder
import de.majuwa.android.pdfscan.render.RecognitionException
import de.majuwa.android.pdfscan.render.ReportBuilder
import de.majuwa.android.pdfscan.render.SessionPages
import de.majuwa.android.pdfscan.render.correctedPage
import de.majuwa.android.pdfscan.render.encode
import de.majuwa.android.pdfscan.render.exportText
import de.majuwa.android.pdfscan.render.read
import de.majuwa.android.pdfscan.settings.AppPreferences
import de.majuwa.android.pdfscan.settings.KeystoreCipher
import de.majuwa.android.pdfscan.settings.ModelSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

private const val SCAN_FOLDER = "scan"

/** The saved name of the photo that the camera app of this activity was asked to take. */
private const val CAPTURE_KEY = "capture"

/** The saved page that the photo of the camera app is a shot of. */
private const val CAPTURE_SHOT_KEY = "captureShot"

/** The saved page that the picked photos are shots of. */
private const val PICK_SHOT_KEY = "pickShot"

/** Whether the export that waits for its location is to be searchable. */
private const val TEXT_KEY = "text"

/**
 * What all activities of the process share. Each activity has its own ViewModel, and a second copy
 * of the scan would overwrite the changes of the first.
 */
private class SharedScan(
    application: Application,
) {
    val renderer = PageRenderer()
    val session =
        ScanSession(
            DraftStore(File(application.filesDir, SCAN_FOLDER)),
            ::isReadable,
            suggest = { suggestedOutline(renderer, it) },
        )
    private val ocr = MlKitOcrEngine()
    val exporter =
        PdfExporter(
            application.cacheDir,
            { page, format, withText -> renderer.encode(session.photoFile(page.photo), page, format, ocr, withText) },
            storedText = session::exportText,
        )
    val reports =
        ReportBuilder(
            stored = session::reading,
            read = { page, format -> renderer.read(session.photoFile(page.photo), page, format, ocr) },
            store = session::storeReading,
            corrected = session::correctedPage,
        )

    private val modelSettings = ModelSettings(AppPreferences(application), KeystoreCipher())
    private val client = OpenRouter(UrlTransport())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val reading =
        ReadingRun(
            scope,
            ReadingJob(SessionPages(session, renderer, reports), client),
            modelSettings,
            pageIds = {
                session
                    .draft()
                    ?.pages
                    .orEmpty()
                    .map { it.id }
            },
        )
    val models = SettingsState(scope, modelSettings, client, onKeyRemoved = reading::cancel)

    init {
        // Once per process: later it could hit the file of a running export.
        exporter.deleteLeftovers()
    }
}

// Only used on the main thread.
private var sharedScan: SharedScan? = null

/** The two views of the page editor. */
enum class EditorView { OUTLINE, RESULT }

sealed interface Screen {
    data object Pages : Screen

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

    data class ImportFailed(
        val count: Int,
    ) : Message
}

/** [page] is 0 until the first page is in work. */
data class ExportProgress(
    val page: Int = 0,
    val count: Int = 0,
)

class ScanViewModel(
    application: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(application) {
    private val shared = sharedScan ?: SharedScan(application).also { sharedScan = it }
    private val session = shared.session
    private val renderer = shared.renderer
    private val exporter = shared.exporter
    private var exportJob: Job? = null

    private val mutableScreen = MutableStateFlow<Screen>(Screen.Pages)
    private val mutableMessage = MutableStateFlow<Message?>(null)
    private val mutableImporting = MutableStateFlow(false)
    private val mutableExport = MutableStateFlow<ExportProgress?>(null)
    private val mutableUnreadPage = MutableStateFlow<Int?>(null)

    private val reportRun = ReportRun(viewModelScope, session.state, shared.reports)
    private val captureShot = shotTarget(CAPTURE_SHOT_KEY)
    private val pickShot = shotTarget(PICK_SHOT_KEY)

    val camera =
        CameraRun(
            viewModelScope,
            session,
            owner = this,
            isShown = { screen.value is Screen.Camera },
            stored = ::captured,
            report = ::report,
        )
    val images = PageImages(renderer, session::photoFile)
    val reading: ReadingRun = shared.reading
    val models: SettingsState = shared.models
    val scan: StateFlow<ScanState> = session.state
    val reportState: StateFlow<ReportState> = reportRun.state
    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()
    val message: StateFlow<Message?> = mutableMessage.asStateFlow()
    val importing: StateFlow<Boolean> = mutableImporting.asStateFlow()
    val export: StateFlow<ExportProgress?> = mutableExport.asStateFlow()

    /** The page whose text could not be read, until the user answered. */
    val unreadPage: StateFlow<Int?> = mutableUnreadPage.asStateFlow()

    init {
        viewModelScope.launch { session.load() }
        // A finished reading changes what the report says.
        viewModelScope.launch {
            reading.state.collect {
                if (it.ended && screen.value == Screen.Report) reportRun.start()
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
            reportRun.start()
        }
    }

    fun report(message: Message) {
        mutableMessage.value = message
    }

    fun messageShown() {
        mutableMessage.value = null
    }

    fun change(block: suspend ScanSession.() -> Unit) {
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
        val opened =
            saving {
                session.capture(this) {
                    saved[CAPTURE_KEY] = it.name
                    captureShot.keep(shotOf)
                    launch(it)
                }
            }
        if (opened == false) report(Message.NoCamera)
    }

    override fun onCleared() {
        session.abandonCapture(this)
    }

    fun captureFinished(success: Boolean) {
        val photo = saved.get<String>(CAPTURE_KEY)
        val shotOf = captureShot.current()
        viewModelScope.launch {
            val result = saving { session.captureFinished(success, photo, shotOf) }
            // Kept until here; a capture that started meanwhile has stored its own name.
            if (saved.get<String>(CAPTURE_KEY) == photo) saved.remove<String>(CAPTURE_KEY)
            result?.let { captured(it, open = true) }
        }
    }

    /** What both ways of taking a photo do with its result. [open] shows the editor of the page. */
    private fun captured(
        result: CaptureResult,
        open: Boolean,
    ) {
        when (result) {
            is CaptureResult.Added -> {
                if (open) show(Screen.Editor(result.photo))
                change { suggestOutline(result.photo) }
            }

            is CaptureResult.ShotAdded -> {
                if (open) show(Screen.Editor(result.page, EditorView.RESULT))
                change { suggestOutline(result.page, result.photo) }
            }

            CaptureResult.Unreadable -> {
                report(Message.PhotoUnreadable)
            }

            CaptureResult.Nothing -> {}
        }
    }

    /** Says for which page shots are about to be picked. */
    fun prepareShotImport(page: String) = pickShot.keep(page)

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
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            mutableImporting.value = true
            try {
                val failed = saving { session.import(uris.map { { resolver.openInputStream(it) } }, shotOf) }
                if (failed != null && failed > 0) report(Message.ImportFailed(failed))
                // The merge is to be seen.
                val editor = screen.value as? Screen.Editor
                if (shotOf != null && editor?.page == shotOf) show(editor.copy(view = EditorView.RESULT))
            } finally {
                mutableImporting.value = false
            }
        }
    }

    /** Says how to export to the location that the user is about to choose. */
    fun prepareExport(withText: Boolean) {
        saved[TEXT_KEY] = withText
        unreadPageShown()
    }

    fun unreadPageShown() {
        mutableUnreadPage.value = null
    }

    fun export(uri: Uri) {
        val withText = saved.get<Boolean>(TEXT_KEY) ?: true
        val target = DocumentTarget(getApplication<Application>().contentResolver, uri)
        mutableExport.value = ExportProgress()
        exportJob =
            viewModelScope.launch {
                try {
                    val draft = session.draft() ?: throw IOException("The scan cannot be read")
                    exporter.export(draft, target, withText) { page, count ->
                        mutableExport.value = ExportProgress(page, count)
                    }
                    report(Message.Exported)
                } catch (e: CancellationException) {
                    report(Message.ExportCancelled)
                    throw e
                } catch (e: RecognitionException) {
                    mutableUnreadPage.value = e.page
                } catch (ignored: IOException) {
                    report(Message.ExportFailed)
                } catch (ignored: IllegalStateException) {
                    // The renderer is busy, or a page could not be encoded.
                    report(Message.ExportFailed)
                } catch (ignored: SecurityException) {
                    report(Message.ExportFailed)
                } finally {
                    mutableExport.value = null
                }
            }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    private suspend fun <T> saving(block: suspend () -> T): T? =
        try {
            block()
        } catch (ignored: IOException) {
            report(Message.SaveFailed)
            null
        }
}

/** A photo whose outline cannot be looked for keeps the default one. */
private suspend fun suggestedOutline(
    renderer: PageRenderer,
    photo: File,
): Quad? =
    try {
        renderer.suggestOutline(photo)
    } catch (ignored: IOException) {
        null
    }

private fun isReadable(photo: File): Boolean =
    try {
        PhotoDecoder.read(photo)
        true
    } catch (ignored: IOException) {
        false
    }
