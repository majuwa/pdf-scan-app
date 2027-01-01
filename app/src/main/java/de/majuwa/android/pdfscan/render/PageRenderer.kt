package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.renderKey
import de.majuwa.android.pdfscan.fill.BackgroundFill
import de.majuwa.android.pdfscan.imaging.EdgeDetector
import de.majuwa.android.pdfscan.imaging.GlareDetector
import de.majuwa.android.pdfscan.imaging.GlareMask
import de.majuwa.android.pdfscan.imaging.MergeSummary
import de.majuwa.android.pdfscan.imaging.PageArea
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.PageRect
import de.majuwa.android.pdfscan.imaging.PageSize
import de.majuwa.android.pdfscan.imaging.PaperEstimator
import de.majuwa.android.pdfscan.imaging.PaperField
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.Resampler
import de.majuwa.android.pdfscan.imaging.SheenReduction
import de.majuwa.android.pdfscan.imaging.area
import de.majuwa.android.pdfscan.imaging.trimmed
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.FILL_VERSION
import de.majuwa.android.pdfscan.text.FillAreas
import de.majuwa.android.pdfscan.text.GLARE_VERSION
import de.majuwa.android.pdfscan.text.GlareAreas
import de.majuwa.android.pdfscan.text.OCR_VERSION
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.Recognition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Long edge of the rendering from which the paper white and the glare are estimated. */
private const val ANALYSIS_EDGE = 1024
private const val BAND_ROWS = 128
private const val MM_PER_INCH = 25.4

/** One renderer turn for the whole app, to limit memory. */
private val appGate = RenderGate()

/**
 * A rendered page. [size] is the full output size of the page, also when [bitmap] is a smaller
 * preview. [paper] is the estimated paper white, or null when correction is switched off. [glare]
 * is found in the uncorrected page, whether correction is on or not. Everything is measured on the
 * page after its shots were merged; [merge] tells what that did, null for a page with one shot.
 */
class RenderedPage(
    val bitmap: Bitmap,
    val size: PageSize,
    val paper: PaperField?,
    val glare: GlareMask,
    val merge: MergeSummary? = null,
)

/** What the small uncorrected rendering of a page tells about its light. */
private class Analysis(
    val paper: PaperField?,
    val glare: GlareMask,
    val sheen: SheenReduction?,
) {
    /** Corrects a band of the page in place. */
    fun correct(
        band: IntArray,
        width: Int,
        height: Int,
        firstRow: Int,
        rows: Int,
    ) {
        // Glare adds light, so it is taken off before the paper white divides.
        sheen?.apply(band, width, height, firstRow, rows)
        paper?.apply(band, width, height, firstRow, rows)
    }
}

/** Renders a page from its original photo, for previews and the export alike. */
class PageRenderer(
    private val gate: RenderGate = appGate,
) {
    private val merger = ShotMerger()

    /**
     * Renders [page] of [photo] in [format]. Further shots of the page lie in the folder of [photo].
     * With [maxEdge] the longer side has at most that many pixels. Throws [UnreadablePhotoException]
     * or [RenderBusyException]; can be cancelled. A further shot that cannot be read does not fail
     * the page.
     */
    suspend fun render(
        photo: File,
        page: Page,
        format: PageFormat,
        maxEdge: Int? = null,
    ): RenderedPage =
        withContext(Dispatchers.Default) {
            gate.run {
                val source = PhotoDecoder.read(photo)
                val area =
                    page.outline
                        .turned(page.quarterTurns)
                        .area()
                        .trimmed()
                val size = PageSize.of(area, source.uprightWidth, source.uprightHeight, format)
                val first = ShotSource(source, area)
                // Aligned first, so that its pictures are gone before the output is allocated.
                val plan =
                    if (page.shots.isEmpty()) {
                        null
                    } else {
                        val (width, height) = analysisSize(size)
                        merger.plan(FirstShot(photo, first, width, height), page, format) { ensureActive() }
                    }
                // The first shot, or the one that is used alone. A cached plan holds its own object of the
                // first shot, so which it is, is told by number: equal keys give equal pictures.
                val base = plan?.takeIf { it.summary.alone != 0 }?.base ?: first
                // Estimated first, so that its bitmap is gone before the large one is decoded.
                val analysis = analyse(base, first, size, page, plan)
                ensureActive()

                val scale = minOf(1.0, (maxEdge ?: Int.MAX_VALUE).toDouble() / maxOf(size.widthPx, size.heightPx))
                val width = (size.widthPx * scale).roundToInt().coerceAtLeast(1)
                val height = (size.heightPx * scale).roundToInt().coerceAtLeast(1)
                val merged = plan?.takeIf { it.blend != null }
                val bitmap =
                    withPagePixels(
                        base.photo,
                        base.area,
                        // Another shot than the first can have another resolution.
                        if (base === first) size.sourceDpi / (size.dpi * scale) else density(base, width),
                        width,
                        height,
                    ) { resampler ->
                        // With donors, the light is corrected after they are in.
                        draw(resampler, width, height, analysis.takeIf { merged == null })
                    }
                if (merged != null) finishMerged(bitmap, merged, analysis)
                RenderedPage(bitmap, size, analysis.paper, analysis.glare, plan?.summary)
            }
        }

    /**
     * The whole upright photo with a longer side of at most [maxEdge] pixels, for setting the outline.
     * Throws [UnreadablePhotoException] or [RenderBusyException]; can be cancelled.
     */
    suspend fun photo(
        photo: File,
        maxEdge: Int,
    ): Bitmap =
        withContext(Dispatchers.Default) {
            gate.run {
                val source = PhotoDecoder.read(photo)
                val longest = maxOf(source.uprightWidth, source.uprightHeight)
                val scale = minOf(1.0, maxEdge.toDouble() / longest)
                val width = (source.uprightWidth * scale).roundToInt().coerceAtLeast(1)
                val height = (source.uprightHeight * scale).roundToInt().coerceAtLeast(1)
                withPagePixels(source, WHOLE_PHOTO.area(), 1 / scale, width, height) { draw(it, width, height, null) }
            }
        }

    /**
     * The outline of the page that [photo] shows, or null when none is found. It does not wait for
     * the renderer's turn: the reduced photo that it decodes is small.
     * Throws [UnreadablePhotoException].
     */
    suspend fun suggestOutline(photo: File): Quad? =
        withContext(Dispatchers.Default) {
            val source = PhotoDecoder.read(photo)
            val longest = maxOf(source.uprightWidth, source.uprightHeight)
            val scale = minOf(1.0, EdgeDetector.LONG_EDGE.toDouble() / longest)
            val width = (source.uprightWidth * scale).roundToInt().coerceAtLeast(1)
            val height = (source.uprightHeight * scale).roundToInt().coerceAtLeast(1)
            val pixels = IntArray(width * height)
            withPagePixels(source, WHOLE_PHOTO.area(), 1 / scale, width, height) { it.fill(0, height, pixels) }
            ensureActive()
            EdgeDetector.detect(pixels, width, height)
        }

    /** Puts the further shots into [bitmap] and then corrects its light, all in place. */
    private fun CoroutineScope.finishMerged(
        bitmap: Bitmap,
        plan: ShotPlan,
        analysis: Analysis,
    ) {
        var complete = false
        try {
            val rows = BitmapRows(bitmap)
            plan.blendInto(rows, bitmap.width, bitmap.height) { ensureActive() }
            val band = IntArray(bitmap.width * minOf(BAND_ROWS, bitmap.height))
            for (row in 0 until bitmap.height step BAND_ROWS) {
                ensureActive()
                val count = minOf(BAND_ROWS, bitmap.height - row)
                rows.read(row, count, band)
                analysis.correct(band, bitmap.width, bitmap.height, row, count)
                rows.write(row, count, band)
            }
            complete = true
        } finally {
            if (!complete) bitmap.recycle()
        }
    }

    /** Fills a new bitmap band by band, so that it can be cancelled. */
    private fun CoroutineScope.draw(
        resampler: Resampler,
        width: Int,
        height: Int,
        analysis: Analysis?,
    ): Bitmap {
        val output = createBitmap(width, height)
        var complete = false
        try {
            val band = IntArray(width * minOf(BAND_ROWS, height))
            for (row in 0 until height step BAND_ROWS) {
                ensureActive()
                val rows = minOf(BAND_ROWS, height - row)
                resampler.fill(row, rows, band)
                analysis?.correct(band, width, height, row, rows)
                output.setPixels(band, 0, width, 0, row, width, rows)
            }
            complete = true
            return output
        } finally {
            if (!complete) output.recycle()
        }
    }

    /** Uses only the photos, outlines and format, so preview and export get the same result. */
    private fun CoroutineScope.analyse(
        base: ShotSource,
        first: ShotSource,
        size: PageSize,
        page: Page,
        plan: ShotPlan?,
    ): Analysis {
        val (width, height) = analysisSize(size)
        val dpi = ANALYSIS_EDGE / (maxOf(size.widthMm, size.heightMm) / MM_PER_INCH)
        val pixels = IntArray(width * height)
        val perOutput = if (base === first) size.sourceDpi / dpi else density(base, width)
        withPagePixels(base.photo, base.area, perOutput, width, height) { it.fill(0, height, pixels) }
        plan?.blendInto(ArrayRows(pixels, width), width, height) { ensureActive() }
        val glare = GlareDetector.detect(pixels, width, height)
        return Analysis(
            paper = if (page.correction) PaperEstimator.estimate(pixels, width, height) else null,
            glare = glare,
            sheen = if (page.reduceGlare) SheenReduction.of(pixels, glare) else null,
        )
    }
}

/** The size of the small rendering of a page of [size]. */
private fun analysisSize(size: PageSize): Pair<Int, Int> {
    val longMm = maxOf(size.widthMm, size.heightMm)
    return (size.widthMm / longMm * ANALYSIS_EDGE).roundToInt() to (size.heightMm / longMm * ANALYSIS_EDGE).roundToInt()
}

/**
 * Renders [page] at full size and encodes it for the PDF. With [readText] its text is read by
 * [ocr]; without, the page has none.
 *
 * An abandoned recognition still holds its bitmap. With [readText] the page waits for it and fails
 * with an [OcrException] when it does not end. Without, it waits a few seconds only and then
 * renders although the other bitmap is still there.
 */
suspend fun PageRenderer.encode(
    photo: File,
    page: Page,
    format: PageFormat,
    ocr: OcrEngine? = null,
    readText: Boolean = true,
): EncodedPage {
    if (readText) ocr?.awaitIdle() else ocr?.waitBriefly()
    return render(photo, page, format).encode(ocr.takeIf { readText })
}

/** Encodes the page for the PDF, reads its text with [ocr] and releases its bitmap. */
suspend fun RenderedPage.encode(ocr: OcrEngine? = null): EncodedPage =
    withContext(Dispatchers.Default) {
        val widthPx = bitmap.width
        val heightPx = bitmap.height
        var handedOver = false
        try {
            // Encoded first, because the engine takes the bitmap over. Both see the same pixels.
            val jpeg = encodeJpeg(bitmap)
            ensureActive()
            val text =
                if (ocr == null) {
                    PageText()
                } else {
                    handedOver = true
                    ocr.read(bitmap)
                }
            EncodedPage(jpeg, widthPx, heightPx, size.widthMm, size.heightMm, text)
        } finally {
            if (!handedOver) bitmap.recycle()
        }
    }

private fun PageRect.box() = Box(left, top, right, bottom)

/**
 * Renders [page] at full size, as for the export, and reads its glare areas and its text. When only
 * the recognition of this page fails, the reading has no text. Throws [OcrException] when an earlier
 * recognition does not end, besides what [PageRenderer.render] throws.
 */
suspend fun PageRenderer.read(
    photo: File,
    page: Page,
    format: PageFormat,
    ocr: OcrEngine,
): PageReading {
    ocr.awaitIdle()
    val rendered = render(photo, page, format)
    val glare =
        GlareAreas(
            GLARE_VERSION,
            areas = rendered.glare.areas().map(PageRect::box),
            covered = rendered.glare.runs().map(PageRect::box),
            judged = rendered.glare.judged,
        )
    // Measured before the recognition takes the bitmap over.
    val fill =
        withContext(Dispatchers.Default) {
            val patches =
                BackgroundFill.candidates(
                    BitmapPixelSource(rendered.bitmap),
                    rendered.glare,
                ) { ensureActive() }
            val aspect = rendered.bitmap.width.toDouble() / rendered.bitmap.height
            FillAreas(FILL_VERSION, patches.map { it.area }, aspect)
        }
    val recognition =
        try {
            Recognition(OCR_VERSION, ocr.read(rendered.bitmap))
        } catch (ignored: OcrException) {
            null
        }
    return PageReading(page.renderKey(format), recognition, glare, fill)
}
