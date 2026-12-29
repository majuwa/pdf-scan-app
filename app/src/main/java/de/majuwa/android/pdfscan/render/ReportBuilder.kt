package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.activeRebuild
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.Corrected
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageReport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** Makes the review report, reading only the pages that have no current reading. */
class ReportBuilder(
    private val stored: suspend (Page, PageFormat) -> PageReading?,
    private val read: suspend (Page, PageFormat) -> PageReading,
    private val store: suspend (String, PageReading) -> Unit,
    /** The text of the page after models read it, or null when none did. */
    private val corrected: suspend (Page, PageFormat) -> Corrected? = { _, _ -> null },
) {
    /** [progress] gets the number of the page in work and the page count. Can be cancelled. */
    suspend fun build(
        draft: Draft,
        progress: (Int, Int) -> Unit,
    ): List<PageReport> =
        draft.pages.mapIndexed { index, page ->
            currentCoroutineContext().ensureActive()
            progress(index + 1, draft.pages.size)
            val reading = reading(page, draft.format)
            val report = PageReport.of(page.id, index + 1, reading, corrected(page, draft.format))
            report.copy(retyped = page.activeRebuild(draft.format) != null)
        }

    /** The stored reading of [page], else a new one; null when the page cannot be read. */
    suspend fun reading(
        page: Page,
        format: PageFormat,
    ): PageReading? {
        val known = stored(page, format)
        if (known?.currentText != null && known.currentGlare != null) return known
        val fresh =
            try {
                read(page, format)
            } catch (ignored: IOException) {
                return known
            } catch (ignored: RenderBusyException) {
                return known
            }
        // A recognition that failed this time does not take away one that is still good.
        val made = if (fresh.currentText == null && known?.currentText != null) fresh.withTextOf(known) else fresh
        try {
            store(page.id, made)
        } catch (ignored: IOException) {
            // The report is complete without it; the page is read again next time.
        }
        return made
    }

    private fun PageReading.withTextOf(other: PageReading) = copy(recognition = other.recognition)
}
