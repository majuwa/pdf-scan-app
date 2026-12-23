package de.majuwa.android.pdfscan.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.DraftStore
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.render.DocumentTarget
import de.majuwa.android.pdfscan.render.PageRenderer
import de.majuwa.android.pdfscan.render.PdfExporter
import de.majuwa.android.pdfscan.render.PhotoDecoder
import de.majuwa.android.pdfscan.render.encode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

private const val SCAN_FOLDER = "scan"

/** The two views of the page editor. */
enum class EditorView { OUTLINE, RESULT }

sealed interface Screen {
    data object Pages : Screen

    data class Editor(
        val photo: String,
        val view: EditorView = EditorView.OUTLINE,
    ) : Screen
}

/** Something to tell the user once. */
sealed interface Message {
    data object PhotoUnreadable : Message

    data object NoCamera : Message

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
) : AndroidViewModel(application) {
    private val renderer = PageRenderer()
    private val session = ScanSession(DraftStore(File(application.filesDir, SCAN_FOLDER)), ::isReadable)
    private val exporter =
        PdfExporter(application.cacheDir, { page, format ->
            renderer.encode(session.photoFile(page.photo), page, format)
        })
    private var exportJob: Job? = null

    private val mutableScreen = MutableStateFlow<Screen>(Screen.Pages)
    private val mutableMessage = MutableStateFlow<Message?>(null)
    private val mutableImporting = MutableStateFlow(false)
    private val mutableExport = MutableStateFlow<ExportProgress?>(null)

    val images = PageImages(renderer, session::photoFile)
    val scan: StateFlow<ScanState> = session.state
    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()
    val message: StateFlow<Message?> = mutableMessage.asStateFlow()
    val importing: StateFlow<Boolean> = mutableImporting.asStateFlow()
    val export: StateFlow<ExportProgress?> = mutableExport.asStateFlow()

    init {
        exporter.deleteLeftovers()
        viewModelScope.launch { session.load() }
    }

    fun show(screen: Screen) {
        mutableScreen.value = screen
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

    /** The file for the camera app, or null when the capture cannot start. */
    suspend fun prepareCapture(): File? = saving { session.prepareCapture() }

    fun captureFinished(success: Boolean) {
        viewModelScope.launch {
            when (val result = saving { session.captureFinished(success) }) {
                is CaptureResult.Added -> show(Screen.Editor(result.photo))
                CaptureResult.Unreadable -> report(Message.PhotoUnreadable)
                CaptureResult.Nothing, null -> Unit
            }
        }
    }

    fun captureUnavailable() {
        report(Message.NoCamera)
        change { captureFinished(false) }
    }

    fun importPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            mutableImporting.value = true
            try {
                val failed = saving { session.import(uris.map { { resolver.openInputStream(it) } }) }
                if (failed != null && failed > 0) report(Message.ImportFailed(failed))
            } finally {
                mutableImporting.value = false
            }
        }
    }

    fun export(uri: Uri) {
        val target = DocumentTarget(getApplication<Application>().contentResolver, uri)
        mutableExport.value = ExportProgress()
        exportJob =
            viewModelScope.launch {
                try {
                    val draft = session.draft() ?: throw IOException("The scan cannot be read")
                    exporter.export(draft, target) { page, count -> mutableExport.value = ExportProgress(page, count) }
                    report(Message.Exported)
                } catch (e: CancellationException) {
                    report(Message.ExportCancelled)
                    throw e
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

private fun isReadable(photo: File): Boolean =
    try {
        PhotoDecoder.read(photo)
        true
    } catch (ignored: IOException) {
        false
    }
