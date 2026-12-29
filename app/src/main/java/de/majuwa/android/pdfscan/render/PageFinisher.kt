package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.activeRebuild
import de.majuwa.android.pdfscan.fill.BackgroundFill
import de.majuwa.android.pdfscan.fill.FillPatch
import de.majuwa.android.pdfscan.fill.awayFromText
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

private const val BAND_ROWS = 128

/**
 * A page that was to be filled or retyped, rendered at full size; both are painted into [rendered]
 * already. [result] is null when retyping was not asked for, and [text] when it could not be read.
 * [filled] is the number of areas that were filled.
 */
class FinishedPage(
    val rendered: RenderedPage,
    val text: PageText?,
    val result: RebuildResult?,
    val filled: Int = 0,
)

/**
 * Fills and retypes pages, for the preview and the export alike, so that both show the same. It
 * renders at full size; only one page bitmap exists at a time. What is filled is measured on the very
 * pixels that are filled. The text recognition never sees them.
 */
class PageFinisher(
    private val renderer: PageRenderer,
    private val ocr: OcrEngine,
    private val photoFile: (String) -> File,
    /** The stored reading of the page, or a new one. */
    private val reading: suspend (Page, PageFormat) -> PageReading?,
    private val corrected: suspend (Page, PageFormat) -> Corrected?,
    /** The stored reading only, for an export without text. */
    private val stored: suspend (Page, PageFormat) -> PageReading? = reading,
) {
    /**
     * The caller releases the bitmap of the result. Without [withText] nothing is recognised or
     * retyped, and the page is filled only when a stored reading says where its text is.
     */
    suspend fun finish(
        page: Page,
        format: PageFormat,
        withText: Boolean = true,
    ): FinishedPage {
        // The reading needs a rendering of its own, which the recognition consumes.
        val read = if (withText) reading(page, format) else stored(page, format)
        val model = corrected(page, format)
        val text = model?.text ?: read?.currentText
        if (withText) ocr.awaitIdle() else ocr.waitBriefly()
        val rendered = renderer.render(photoFile(page.photo), page, format)
        var complete = false
        try {
            val finished =
                withContext(Dispatchers.Default) {
                    val patches = patches(rendered, page, read?.currentText, model)
                    if (patches.isNotEmpty()) fill(rendered.bitmap, patches)
                    val retype = withText && page.activeRebuild(format) != null
                    val result = if (retype) retype(rendered, page, format, text, read, model) else null
                    FinishedPage(rendered, text, result, patches.size)
                }
            complete = true
            return finished
        } finally {
            if (!complete) rendered.bitmap.recycle()
        }
    }

    /** The page for the PDF, or null when it is neither to be filled nor approved for retyping. */
    suspend fun encode(
        page: Page,
        format: PageFormat,
        withText: Boolean = true,
    ): EncodedPage? {
        val retype = withText && page.activeRebuild(format) != null
        if (!retype && !page.fillBackground) return null
        val finished = finish(page, format, withText)
        val image =
            try {
                finished.rendered.encode()
            } finally {
                // Also when cancelled before the encoder took it over.
                finished.rendered.bitmap.recycle()
            }
        if (!withText) return image
        val text = finished.text ?: throw OcrException("The text of a finished page could not be read")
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

    /** The areas of this rendering that are filled; none unless the page asks for it. */
    private fun CoroutineScope.patches(
        rendered: RenderedPage,
        page: Page,
        recognised: PageText?,
        model: Corrected?,
    ): List<FillPatch> {
        if (!page.fillBackground || recognised == null) return emptyList()
        val found = BackgroundFill.candidates(BitmapPixelSource(rendered.bitmap), rendered.glare) { ensureActive() }
        val aspect = rendered.bitmap.width.toDouble() / rendered.bitmap.height
        val free = awayFromText(found.map { it.area }, listOfNotNull(recognised, model?.text), aspect).toSet()
        return found.filter { it.area in free }
    }

    private fun CoroutineScope.retype(
        rendered: RenderedPage,
        page: Page,
        format: PageFormat,
        text: PageText?,
        read: PageReading?,
        model: Corrected?,
    ): RebuildResult {
        val hindrance = hindrance(rendered.paper?.model, text)
        if (hindrance != null || text == null) return RebuildResult.PageImage(hindrance ?: Fallback.NO_TEXT)
        val input =
            RebuildInput(
                text,
                heightMm = rendered.size.heightMm,
                dpi = rendered.size.dpi,
                glare = rendered.glare.runs().map { Box(it.left, it.top, it.right, it.bottom) },
                keep = page.activeRebuild(format)?.keep.orEmpty(),
                certain = certainWords(text, read?.currentText, model),
                recognised = read?.currentText ?: text,
            )
        val source = BitmapPixelSource(rendered.bitmap)
        val result = RebuildPlanner(source, input, TrueTypeFont.visible) { ensureActive() }.plan()
        if (result is RebuildResult.Retyped) paint(rendered.bitmap, result::paint)
        return result
    }

    private fun CoroutineScope.fill(
        bitmap: Bitmap,
        patches: List<FillPatch>,
    ) = paint(bitmap) { band, row, count ->
        patches.forEach { it.apply(band, bitmap.width, bitmap.height, row, count) }
    }

    /** Changes the bitmap band by band with [change], which gets the band, its first row and its rows. */
    private fun CoroutineScope.paint(
        bitmap: Bitmap,
        change: (IntArray, Int, Int) -> Unit,
    ) {
        val rows = BitmapRows(bitmap)
        val band = IntArray(bitmap.width * minOf(BAND_ROWS, bitmap.height))
        for (row in 0 until bitmap.height step BAND_ROWS) {
            ensureActive()
            val count = minOf(BAND_ROWS, bitmap.height - row)
            rows.read(row, count, band)
            change(band, row, count)
            rows.write(row, count, band)
        }
    }
}
