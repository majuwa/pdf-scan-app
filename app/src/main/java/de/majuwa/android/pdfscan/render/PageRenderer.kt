package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.renderKey
import de.majuwa.android.pdfscan.imaging.EdgeDetector
import de.majuwa.android.pdfscan.imaging.GlareDetector
import de.majuwa.android.pdfscan.imaging.GlareMask
import de.majuwa.android.pdfscan.imaging.PageArea
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.PageRect
import de.majuwa.android.pdfscan.imaging.PageSize
import de.majuwa.android.pdfscan.imaging.PaperEstimator
import de.majuwa.android.pdfscan.imaging.PaperField
import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.Resampler
import de.majuwa.android.pdfscan.imaging.SheenReduction
import de.majuwa.android.pdfscan.imaging.area
import de.majuwa.android.pdfscan.imaging.trimmed
import de.majuwa.android.pdfscan.text.Box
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

private val WHOLE_PHOTO = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))

/** One renderer turn for the whole app, to limit memory. */
private val appGate = RenderGate()

/**
 * A rendered page. [size] is the full output size of the page, also when [bitmap] is a smaller
 * preview. [paper] is the estimated paper white, or null when correction is switched off. [glare]
 * is found in the uncorrected page, whether correction is on or not.
 */
class RenderedPage(
    val bitmap: Bitmap,
    val size: PageSize,
    val paper: PaperField?,
    val glare: GlareMask,
)

/** What the small uncorrected rendering of a page tells about its light. */
private class Analysis(
    val paper: PaperField?,
    val glare: GlareMask,
    val sheen: SheenReduction?,
)

/** Renders a page from its original photo, for previews and the export alike. */
class PageRenderer(
    private val gate: RenderGate = appGate,
) {
    /**
     * Renders [page] of [photo] in [format]. With [maxEdge] the longer side has at most that many
     * pixels. Throws [UnreadablePhotoException] or [RenderBusyException]; can be cancelled.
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
                // Estimated first, so that its bitmap is gone before the large one is decoded.
                val analysis = analyse(source, area, size, page)
                ensureActive()

                val scale = minOf(1.0, (maxEdge ?: Int.MAX_VALUE).toDouble() / maxOf(size.widthPx, size.heightPx))
                val width = (size.widthPx * scale).roundToInt().coerceAtLeast(1)
                val height = (size.heightPx * scale).roundToInt().coerceAtLeast(1)
                val bitmap =
                    withPagePixels(source, area, size.sourceDpi / (size.dpi * scale), width, height) { resampler ->
                        draw(resampler, width, height, analysis)
                    }
                RenderedPage(bitmap, size, analysis.paper, analysis.glare)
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
                // Glare adds light, so it is taken off before the paper white divides.
                analysis?.sheen?.apply(band, width, height, row, rows)
                analysis?.paper?.apply(band, width, height, row, rows)
                output.setPixels(band, 0, width, 0, row, width, rows)
            }
            complete = true
            return output
        } finally {
            if (!complete) output.recycle()
        }
    }

    /** Uses only the photo, outline and format, so preview and export get the same result. */
    private fun analyse(
        source: Photo,
        area: PageArea,
        size: PageSize,
        page: Page,
    ): Analysis {
        val longMm = maxOf(size.widthMm, size.heightMm)
        val width = (size.widthMm / longMm * ANALYSIS_EDGE).roundToInt()
        val height = (size.heightMm / longMm * ANALYSIS_EDGE).roundToInt()
        val dpi = ANALYSIS_EDGE / (longMm / MM_PER_INCH)
        val pixels = IntArray(width * height)
        withPagePixels(source, area, size.sourceDpi / dpi, width, height) { it.fill(0, height, pixels) }
        val glare = GlareDetector.detect(pixels, width, height)
        return Analysis(
            paper = if (page.correction) PaperEstimator.estimate(pixels, width, height) else null,
            glare = glare,
            sheen = if (page.reduceGlare) SheenReduction.of(pixels, glare) else null,
        )
    }

    /** Decodes the outline's region and releases it after [use]. */
    private inline fun <T> withPagePixels(
        source: Photo,
        area: PageArea,
        sourcePerOutput: Double,
        width: Int,
        height: Int,
        use: (Resampler) -> T,
    ): T {
        val bounds = storedRegion(area, source.orientation, source.storedWidth, source.storedHeight)
        val sample = sampleSize(sourcePerOutput, bounds.width, bounds.height)
        val region = bounds.aligned(sample, source.storedWidth, source.storedHeight)
        val decoded = PhotoDecoder.decode(source, region, sample)
        return try {
            val map =
                RegionMap(area.map, source.orientation, source.storedWidth, source.storedHeight, region)
            use(Resampler(BitmapPixelSource(decoded), map, width, height))
        } finally {
            decoded.recycle()
        }
    }
}

private class BitmapPixelSource(
    private val bitmap: Bitmap,
) : PixelSource {
    override val width = bitmap.width
    override val height = bitmap.height

    override fun read(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        destination: IntArray,
    ) = bitmap.getPixels(destination, 0, width, left, top, width, height)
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
    val recognition =
        try {
            Recognition(OCR_VERSION, ocr.read(rendered.bitmap))
        } catch (ignored: OcrException) {
            null
        }
    return PageReading(page.renderKey(format), recognition, glare)
}
