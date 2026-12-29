package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.activeRebuild
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.Corrected
import de.majuwa.android.pdfscan.pdf.TrueTypeFont
import de.majuwa.android.pdfscan.rebuild.Fallback
import de.majuwa.android.pdfscan.rebuild.RebuildInput
import de.majuwa.android.pdfscan.rebuild.RebuildPlanner
import de.majuwa.android.pdfscan.rebuild.RebuildResult
import de.majuwa.android.pdfscan.rebuild.certainWords
import de.majuwa.android.pdfscan.rebuild.hindrance
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

private const val BAND_ROWS = 128

/**
 * A page that was to be retyped, rendered at full size. When [result] is retyped, blank paper and
 * the retyped words are painted white in [rendered] already. [text] is null when it could not be read.
 */
class FinishedPage(
    val rendered: RenderedPage,
    val text: PageText?,
    val result: RebuildResult,
)

/**
 * Retypes pages, for the preview and the export alike, so that both hold the same words. It renders
 * at full size; only one page bitmap exists at a time.
 */
class PageFinisher(
    private val renderer: PageRenderer,
    private val ocr: OcrEngine,
    private val photoFile: (String) -> File,
    /** The stored reading of the page, or a new one. */
    private val reading: suspend (Page, PageFormat) -> PageReading?,
    private val corrected: suspend (Page, PageFormat) -> Corrected?,
) {
    /** The caller releases the bitmap of the result. */
    suspend fun finish(
        page: Page,
        format: PageFormat,
    ): FinishedPage {
        // The reading needs a rendering of its own, which the recognition consumes.
        val read = reading(page, format)
        val model = corrected(page, format)
        val text = model?.text ?: read?.currentText
        ocr.awaitIdle()
        val rendered = renderer.render(photoFile(page.photo), page, format)
        var complete = false
        try {
            val result =
                withContext(Dispatchers.Default) {
                    val hindrance = hindrance(rendered.paper?.model, text)
                    if (hindrance != null || text == null) {
                        RebuildResult.PageImage(hindrance ?: Fallback.NO_TEXT)
                    } else {
                        plan(rendered, page, format, text, read?.currentText, model).also { paint(rendered, it) }
                    }
                }
            complete = true
            return FinishedPage(rendered, text, result)
        } finally {
            if (!complete) rendered.bitmap.recycle()
        }
    }

    /** The page for the PDF, or null when the user has not approved retyping it as it looks now. */
    suspend fun encode(
        page: Page,
        format: PageFormat,
    ): EncodedPage? {
        if (page.activeRebuild(format) == null) return null
        val finished = finish(page, format)
        val image = finished.rendered.encode()
        val text = finished.text ?: throw OcrException("The text of a retyped page could not be read")
        return EncodedPage(
            image.jpeg,
            image.widthPx,
            image.heightPx,
            image.widthMm,
            image.heightMm,
            text,
            (finished.result as? RebuildResult.Retyped)?.set,
        )
    }

    private suspend fun plan(
        rendered: RenderedPage,
        page: Page,
        format: PageFormat,
        text: PageText,
        recognised: PageText?,
        model: Corrected?,
    ): RebuildResult =
        withContext(Dispatchers.Default) {
            val input =
                RebuildInput(
                    text,
                    heightMm = rendered.size.heightMm,
                    dpi = rendered.size.dpi,
                    glare = rendered.glare.runs().map { Box(it.left, it.top, it.right, it.bottom) },
                    keep = page.activeRebuild(format)?.keep.orEmpty(),
                    certain = certainWords(text, recognised, model),
                )
            RebuildPlanner(BitmapPixelSource(rendered.bitmap), input, TrueTypeFont.visible) { ensureActive() }.plan()
        }

    private suspend fun paint(
        rendered: RenderedPage,
        result: RebuildResult,
    ) {
        if (result !is RebuildResult.Retyped) return
        withContext(Dispatchers.Default) {
            val bitmap = rendered.bitmap
            val rows = BitmapRows(bitmap)
            val band = IntArray(bitmap.width * minOf(BAND_ROWS, bitmap.height))
            for (row in 0 until bitmap.height step BAND_ROWS) {
                ensureActive()
                val count = minOf(BAND_ROWS, bitmap.height - row)
                rows.read(row, count, band)
                result.paint(band, row, count)
                rows.write(row, count, band)
            }
        }
    }
}
