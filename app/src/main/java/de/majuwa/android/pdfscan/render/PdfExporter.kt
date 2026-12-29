package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.pdf.PdfWriter
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

private const val CACHE_PREFIX = "export-"
private const val CACHE_SUFFIX = ".pdf"

/** The location that the user chose for the PDF. */
interface ExportTarget {
    /** Whether nothing is stored there yet, so that removing it loses nothing. */
    fun isEmpty(): Boolean

    /** Opens the location for writing and discards what was there. */
    fun open(): OutputStream

    /** Removes the file where the location allows it. */
    fun delete()
}

/** One page, ready for the PDF. */
class EncodedPage(
    val jpeg: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val widthMm: Double,
    val heightMm: Double,
    val text: PageText = PageText(),
    /** The text of a retyped page, which then takes the place of [text]. */
    val set: SetPage? = null,
)

/** The text of page [page] (counted from 1) could not be read, so no file was written. */
class RecognitionException(
    val page: Int,
    cause: OcrException,
) : IOException("The text of page $page could not be read", cause)

/**
 * Writes the scan to a file in [cacheDir] first and copies it to the target only when it is complete.
 */
class PdfExporter(
    private val cacheDir: File,
    /** The last argument says whether the text of the page is wanted. */
    private val renderPage: suspend (Page, PageFormat, Boolean) -> EncodedPage,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** The text that was read on this rendering of the page before, or null. */
    private val storedText: suspend (Page, PageFormat) -> PageText? = { _, _ -> null },
    /**
     * The page when it is retyped or filled, or null for a page that is rendered as it is. The last
     * argument is as for [renderPage].
     */
    private val finish: suspend (Page, PageFormat, Boolean) -> EncodedPage? = { _, _, _ -> null },
) {
    /** Removes the files of exports that the system stopped. */
    fun deleteLeftovers() {
        cacheDir
            .listFiles()
            .orEmpty()
            .filter { it.name.startsWith(CACHE_PREFIX) && it.name.endsWith(CACHE_SUFFIX) }
            .forEach { it.delete() }
    }

    /**
     * Exports all pages of [draft]. [progress] gets the number of the page in work and the page count.
     * With [withText] the PDF is searchable, and a page whose text cannot be read fails the export
     * with a [RecognitionException]. When this fails or is cancelled, no unfinished file stays at
     * [target] if it allows removal.
     */
    suspend fun export(
        draft: Draft,
        target: ExportTarget,
        withText: Boolean = true,
        progress: (Int, Int) -> Unit,
    ) {
        var complete = false
        try {
            withContext(dispatcher) {
                var cache: File? = null
                var opened = false
                try {
                    if (draft.pages.isEmpty()) throw IOException("The scan has no pages")
                    val file = File.createTempFile(CACHE_PREFIX, CACHE_SUFFIX, cacheDir)
                    cache = file
                    write(draft, file, withText, progress)
                    target.open().also { opened = true }.use { copy(file, it) }
                    complete = true
                } finally {
                    cache?.delete()
                    // A file that was there before and was not touched is not ours to remove.
                    if (!complete && (opened || target.isEmpty())) target.delete()
                }
            }
        } catch (e: CancellationException) {
            // Cancelled after the last byte was stored: the export is finished.
            if (!complete) throw e
        }
    }

    private suspend fun write(
        draft: Draft,
        file: File,
        withText: Boolean,
        progress: (Int, Int) -> Unit,
    ) {
        file.outputStream().buffered().use { output ->
            val writer = PdfWriter(output)
            draft.pages.forEachIndexed { index, page ->
                coroutineContext.ensureActive()
                progress(index + 1, draft.pages.size)
                var known: PageText? = null
                val encoded =
                    try {
                        retryWhenBusy {
                            finish(page, draft.format, withText) ?: run {
                                known = if (withText) storedText(page, draft.format) else null
                                renderPage(page, draft.format, withText && known == null)
                            }
                        }
                    } catch (e: OcrException) {
                        throw RecognitionException(index + 1, e)
                    }
                writer.addPage(
                    encoded.jpeg,
                    encoded.widthPx,
                    encoded.heightPx,
                    encoded.widthMm,
                    encoded.heightMm,
                    known ?: encoded.text,
                    encoded.set,
                )
            }
            writer.finish()
        }
    }

    private suspend fun copy(
        file: File,
        output: OutputStream,
    ) {
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = input.read(buffer)
            while (count >= 0) {
                coroutineContext.ensureActive()
                output.write(buffer, 0, count)
                count = input.read(buffer)
            }
        }
        output.flush()
    }
}
