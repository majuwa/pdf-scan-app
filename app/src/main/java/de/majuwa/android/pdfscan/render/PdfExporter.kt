package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.pdf.PdfWriter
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
)

/**
 * Writes the scan to a file in [cacheDir] first and copies it to the target only when it is complete.
 */
class PdfExporter(
    private val cacheDir: File,
    private val renderPage: suspend (Page, PageFormat) -> EncodedPage,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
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
     * When this fails or is cancelled, no unfinished file stays at [target] if it allows removal.
     */
    suspend fun export(
        draft: Draft,
        target: ExportTarget,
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
                    write(draft, file, progress)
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
        progress: (Int, Int) -> Unit,
    ) {
        file.outputStream().buffered().use { output ->
            val writer = PdfWriter(output)
            draft.pages.forEachIndexed { index, page ->
                coroutineContext.ensureActive()
                progress(index + 1, draft.pages.size)
                val encoded = renderPage(page, draft.format)
                writer.addPage(encoded.jpeg, encoded.widthPx, encoded.heightPx, encoded.widthMm, encoded.heightMm)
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
