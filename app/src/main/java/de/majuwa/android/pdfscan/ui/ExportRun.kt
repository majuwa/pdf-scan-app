package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.render.ExportTarget
import de.majuwa.android.pdfscan.render.PdfExporter
import de.majuwa.android.pdfscan.render.RecognitionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** [page] is 0 until the first page is in work. */
data class ExportProgress(
    val page: Int = 0,
    val count: Int = 0,
)

/** The export of one scan to a PDF, as far as the screen shows it. */
class ExportRun(
    private val scope: CoroutineScope,
    private val report: (Message) -> Unit,
) {
    private val mutableProgress = MutableStateFlow<ExportProgress?>(null)
    private val mutableUnreadPage = MutableStateFlow<Int?>(null)
    private var job: Job? = null

    val progress: StateFlow<ExportProgress?> = mutableProgress.asStateFlow()

    /** The page whose text could not be read, until the user answered. */
    val unreadPage: StateFlow<Int?> = mutableUnreadPage.asStateFlow()

    fun start(
        session: ScanSession,
        exporter: PdfExporter,
        target: ExportTarget,
        withText: Boolean,
    ) {
        mutableProgress.value = ExportProgress()
        job =
            scope.launch {
                try {
                    session.load()
                    // A scan that is gone has no pages, so the empty document is removed.
                    val draft = session.draft() ?: Draft()
                    exporter.export(draft, target, withText) { page, count ->
                        mutableProgress.value = ExportProgress(page, count)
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
                    mutableProgress.value = null
                }
            }
    }

    fun unreadPageShown() {
        mutableUnreadPage.value = null
    }

    fun cancel() {
        job?.cancel()
    }
}
