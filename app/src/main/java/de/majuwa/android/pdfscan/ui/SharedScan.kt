package de.majuwa.android.pdfscan.ui

import android.app.Application
import de.majuwa.android.pdfscan.draft.ScanLibrary
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.reading
import de.majuwa.android.pdfscan.draft.storeReading
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.llm.OpenRouter
import de.majuwa.android.pdfscan.llm.ReadingJob
import de.majuwa.android.pdfscan.llm.UrlTransport
import de.majuwa.android.pdfscan.render.MlKitOcrEngine
import de.majuwa.android.pdfscan.render.PageFinisher
import de.majuwa.android.pdfscan.render.PageRenderer
import de.majuwa.android.pdfscan.render.PdfExporter
import de.majuwa.android.pdfscan.render.PhotoDecoder
import de.majuwa.android.pdfscan.render.ReportBuilder
import de.majuwa.android.pdfscan.render.SessionPages
import de.majuwa.android.pdfscan.render.correctedPage
import de.majuwa.android.pdfscan.render.encode
import de.majuwa.android.pdfscan.render.exportText
import de.majuwa.android.pdfscan.render.read
import de.majuwa.android.pdfscan.settings.AppPreferences
import de.majuwa.android.pdfscan.settings.KeystoreCipher
import de.majuwa.android.pdfscan.settings.ModelSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** What belongs to one scan. A job that holds it stays with that scan. */
class OpenScan(
    val session: ScanSession,
    val images: PageImages,
    val exporter: PdfExporter,
    val reports: ReportBuilder,
    val readingTarget: ReadingTarget,
)

/**
 * What all activities of the process share. Each activity has its own ViewModel, and a second copy
 * of a scan would overwrite the changes of the first. Used from the main thread.
 */
internal class SharedScan private constructor(
    private val application: Application,
) {
    private val renderer = PageRenderer()
    private val ocr = MlKitOcrEngine()
    private val thumbnails = ThumbnailCache()
    private val scans = mutableMapOf<String, OpenScan>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OpenRouter(UrlTransport())
    private val modelSettings = ModelSettings(AppPreferences(application), KeystoreCipher())

    val library =
        ScanLibrary(
            application.filesDir,
            newSession = { ScanSession(it, ::isReadable, suggest = { photo -> suggestedOutline(renderer, photo) }) },
        )
    val reading = ReadingRun(scope, modelSettings)
    val models = SettingsState(scope, modelSettings, client, onKeyRemoved = reading::cancel)

    init {
        scope.launch { library.clearTrash() }
    }

    /** The scan [id], or null when no scan can have this id. */
    fun scan(id: String): OpenScan? {
        scans[id]?.let { return it }
        val session = library.session(id) ?: return null
        val made = open(id, session)
        // Once per process, before the first export: later it could hit the file of a running one.
        if (scans.isEmpty()) made.exporter.deleteLeftovers()
        scans[id] = made
        return made
    }

    private fun open(
        id: String,
        session: ScanSession,
    ): OpenScan {
        val reports =
            ReportBuilder(
                stored = session::reading,
                read = { page, format -> renderer.read(session.photoFile(page.photo), page, format, ocr) },
                store = session::storeReading,
                corrected = session::correctedPage,
            )
        val finisher =
            PageFinisher(
                renderer,
                ocr,
                session::photoFile,
                reading = reports::reading,
                stored = session::reading,
                corrected = session::correctedPage,
            )
        val exporter =
            PdfExporter(
                application.cacheDir,
                { page, format, withText ->
                    renderer.encode(session.photoFile(page.photo), page, format, ocr, withText)
                },
                storedText = session::exportText,
                finish = finisher::encode,
            )
        val target =
            ReadingTarget(id, ReadingJob(SessionPages(session, renderer, reports), client)) {
                session
                    .draft()
                    ?.pages
                    .orEmpty()
                    .map { it.id }
            }
        return OpenScan(
            session,
            PageImages(renderer, session::photoFile, thumbnails, finisher),
            exporter,
            reports,
            target,
        )
    }

    companion object {
        // Only used on the main thread.
        private var instance: SharedScan? = null

        fun of(application: Application): SharedScan = instance ?: SharedScan(application).also { instance = it }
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
