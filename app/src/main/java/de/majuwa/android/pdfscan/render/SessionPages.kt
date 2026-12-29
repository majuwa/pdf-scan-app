package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.modelPage
import de.majuwa.android.pdfscan.draft.reading
import de.majuwa.android.pdfscan.draft.renderKey
import de.majuwa.android.pdfscan.draft.storeModelPage
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.Corrected
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.llm.ReadingPages
import de.majuwa.android.pdfscan.llm.Region
import de.majuwa.android.pdfscan.llm.RegionCrops
import de.majuwa.android.pdfscan.llm.chooseRegions
import de.majuwa.android.pdfscan.llm.corrected
import de.majuwa.android.pdfscan.text.PageText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** The text of [page] after models read it, or null when none was asked. */
suspend fun ScanSession.correctedPage(
    page: Page,
    format: PageFormat,
): Corrected? {
    val read = modelPage(page, format)?.takeIf { it.counts } ?: return null
    // The report is made on the main thread.
    return withContext(Dispatchers.Default) { read.corrected() }
}

/** The text for the PDF that is known already: what models read, else the recognised one. */
suspend fun ScanSession.exportText(
    page: Page,
    format: PageFormat,
): PageText? = correctedPage(page, format)?.text ?: reading(page, format)?.currentText

/** The pages of the scan as a run with a model reads them. */
class SessionPages(
    private val session: ScanSession,
    private val renderer: PageRenderer,
    private val readings: ReportBuilder,
) : ReadingPages {
    override suspend fun plan(id: String): ModelPage? {
        val draft = session.draft() ?: return null
        val page = draft.pages.firstOrNull { it.id == id } ?: return null
        session.modelPage(page, draft.format)?.let { return it }
        val reading = readings.reading(page, draft.format)
        val text = reading?.currentText ?: return null
        val glare = reading.currentGlare ?: return null
        val planned =
            ModelPage(
                page.renderKey(draft.format),
                text,
                glare.covered,
                chooseRegions(text, glare.areas, glare.covered),
            )
        return planned.takeIf { session.storeModelPage(id, it) }
    }

    /** The page [id] with the format, if it is still rendered as [renderKey] names it. */
    private suspend fun current(
        id: String,
        renderKey: String,
    ): Pair<Page, PageFormat>? {
        val draft = session.draft() ?: return null
        val page = draft.pages.firstOrNull { it.id == id } ?: return null
        return (page to draft.format).takeIf { page.renderKey(draft.format) == renderKey }
    }

    override suspend fun isCurrent(
        id: String,
        renderKey: String,
    ): Boolean = current(id, renderKey) != null

    override suspend fun crops(
        id: String,
        renderKey: String,
        regions: List<Region>,
    ): List<RegionCrops>? {
        val (page, format) = current(id, renderKey) ?: return null
        return try {
            renderer.crops(session.photoFile(page.photo), page, format, regions)
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalStateException) {
            // The renderer is busy, or a picture could not be encoded.
            null
        }
    }

    override suspend fun save(
        id: String,
        page: ModelPage,
    ): Boolean = session.storeModelPage(id, page)
}
