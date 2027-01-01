package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.Shot
import de.majuwa.android.pdfscan.draft.renderKey
import de.majuwa.android.pdfscan.imaging.AlignmentInput
import de.majuwa.android.pdfscan.imaging.Donor
import de.majuwa.android.pdfscan.imaging.GlareDetector
import de.majuwa.android.pdfscan.imaging.GlareMask
import de.majuwa.android.pdfscan.imaging.LumaPicture
import de.majuwa.android.pdfscan.imaging.MatchLevel
import de.majuwa.android.pdfscan.imaging.MergePlanner
import de.majuwa.android.pdfscan.imaging.MergeSummary
import de.majuwa.android.pdfscan.imaging.PageArea
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.PageMap
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.ShotAligner
import de.majuwa.android.pdfscan.imaging.ShotBlend
import de.majuwa.android.pdfscan.imaging.ShotView
import de.majuwa.android.pdfscan.imaging.area
import de.majuwa.android.pdfscan.imaging.trimmed
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/** Long edge of the photo of a further shot for the alignment. */
private const val ALIGNMENT_PHOTO_EDGE = 3072

/** The reference of the alignment has this many times the pixels of the analysis along each side. */
private const val REFERENCE_SCALE = 2

private const val PLAN_CACHE_SIZE = 32
private const val MERGE_BAND_ROWS = 128

internal val WHOLE_PHOTO = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))

/** A photo and the part of it that the page shows. */
internal class ShotSource(
    val photo: Photo,
    val area: PageArea,
)

/**
 * How a page with several shots is rendered: [base] gives the page, and [blend] puts tiles of the
 * [donors] on top.
 */
internal class ShotPlan(
    val summary: MergeSummary,
    val base: ShotSource,
    val donors: List<ShotSource?>,
    val blend: ShotBlend?,
)

/** The page as the first shot gives it, in the size of the analysis. */
internal class FirstShot(
    val file: File,
    val source: ShotSource,
    val width: Int,
    val height: Int,
)

/** What became of one further shot; [source] is null when it cannot be read or does not match. */
private class Aligned(
    val donor: Donor,
    val source: ShotSource?,
    val read: Boolean = true,
)

/**
 * Aligns the further shots of a page and decides what to take from them. The last plans are kept, so
 * that thumbnail, preview and export of a page share one. Not safe for concurrent use: it belongs to
 * the renderer's turn.
 */
internal class ShotMerger {
    private val plans =
        object : LinkedHashMap<String, ShotPlan>(PLAN_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ShotPlan>): Boolean =
                size > PLAN_CACHE_SIZE
        }

    /** The plan for [page], which has further shots next to [first]; [check] throws to cancel. */
    fun plan(
        first: FirstShot,
        page: Page,
        format: PageFormat,
        check: () -> Unit,
    ): ShotPlan {
        // Correction and glare reduction come after the merge, so they do not change the plan.
        val key = first.file.path + page.copy(correction = false, reduceGlare = false, id = "").renderKey(format)
        plans[key]?.let { return it }
        var complete = true
        val plan = computed(first, page, check) { complete = false }
        // A shot that could not be read is tried again the next time.
        if (complete) plans[key] = plan
        return plan
    }

    private fun computed(
        first: FirstShot,
        page: Page,
        check: () -> Unit,
        unreadable: () -> Unit,
    ): ShotPlan {
        val width = first.width
        val height = first.height
        val pixels = pixels(first.source.photo, first.source.area, width, height)
        val glare = GlareDetector.detect(pixels, width, height)
        val reference =
            luma(first.source.photo, first.source.area, width * REFERENCE_SCALE, height * REFERENCE_SCALE, check)
        val aligned =
            page.shots.map { shot ->
                check()
                align(first, page.quarterTurns, shot, reference, glare, check).also { if (!it.read) unreadable() }
            }
        val view = ShotView(pixels, glare, ShotView.inside(first.source.area.map, glare))
        val merge = MergePlanner(view, aligned.map { it.donor }).plan()
        val donors = aligned.map { it.source }
        val alone = donors.getOrNull(merge.summary.alone - 1)
        return ShotPlan(merge.summary, alone ?: first.source, donors, merge.blend)
    }

    private fun align(
        first: FirstShot,
        quarterTurns: Int,
        shot: Shot,
        reference: LumaPicture,
        glare: GlareMask,
        check: () -> Unit,
    ): Aligned =
        try {
            val photo = PhotoDecoder.read(first.file.resolveSibling(shot.photo))
            val start =
                shot.outline
                    ?.turned(quarterTurns)
                    ?.area()
                    ?.trimmed() ?: first.source.area
            val width = first.width
            val height = first.height

            fun through(map: PageMap) = pixels(photo, PageArea(map, straight = false), width, height)

            val longest = maxOf(photo.uprightWidth, photo.uprightHeight)
            val scale = minOf(1.0, ALIGNMENT_PHOTO_EDGE.toDouble() / longest)
            val whole =
                luma(
                    photo,
                    WHOLE_PHOTO.area(),
                    (photo.uprightWidth * scale).toInt().coerceAtLeast(1),
                    (photo.uprightHeight * scale).toInt().coerceAtLeast(1),
                    check,
                )
            val input =
                AlignmentInput(reference, whole, start.map, glare) {
                    GlareDetector.detect(through(it), width, height)
                }
            // The outline of the first shot too: the found one may be of more than this page.
            val others =
                listOfNotNull(
                    first.source.area.map
                        .takeIf { shot.outline != null },
                )
            val found = ShotAligner(input, check).alignFrom(others)
            if (found.level == MatchLevel.NOT_MATCHED) {
                Aligned(Donor(found.level, null), null)
            } else {
                val pixels = through(found.map)
                val view =
                    ShotView(
                        pixels,
                        GlareDetector.detect(pixels, width, height),
                        ShotView.inside(found.map, glare),
                    )
                val source = ShotSource(photo, PageArea(found.map, straight = false))
                Aligned(Donor(found.level, view, found.blocks), source)
            }
        } catch (ignored: IOException) {
            Aligned(Donor(MatchLevel.NOT_MATCHED, null), null, read = false)
        }
}

/** Photo pixels per output pixel of a page of [width] pixels, measured across the middle. */
internal fun density(
    source: ShotSource,
    width: Int,
): Double {
    val left = DoubleArray(2)
    val right = DoubleArray(2)
    source.area.map.map(0.0, 0.5, left)
    source.area.map.map(1.0, 0.5, right)
    return hypot(
        (right[0] - left[0]) * source.photo.uprightWidth,
        (right[1] - left[1]) * source.photo.uprightHeight,
    ) / width
}

private fun pixels(
    photo: Photo,
    area: PageArea,
    width: Int,
    height: Int,
): IntArray {
    val pixels = IntArray(width * height)
    val perOutput = density(ShotSource(photo, area), width)
    withPagePixels(photo, area, perOutput, width, height) { it.fill(0, height, pixels) }
    return pixels
}

/** Like [pixels], but greyscale and band by band, for large pictures. */
private fun luma(
    photo: Photo,
    area: PageArea,
    width: Int,
    height: Int,
    check: () -> Unit,
): LumaPicture {
    val out = ByteArray(width * height)
    val perOutput = density(ShotSource(photo, area), width)
    withPagePixels(photo, area, perOutput, width, height) { resampler ->
        val band = IntArray(width * minOf(MERGE_BAND_ROWS, height))
        for (row in 0 until height step MERGE_BAND_ROWS) {
            check()
            val rows = minOf(MERGE_BAND_ROWS, height - row)
            resampler.fill(row, rows, band)
            LumaPicture.convert(band, width * rows, out, row * width)
        }
    }
    return LumaPicture(out, width, height)
}

/** Where the pixels of a page are kept while further shots are put into it. */
internal interface PageRows {
    fun read(
        row: Int,
        rows: Int,
        band: IntArray,
    )

    fun write(
        row: Int,
        rows: Int,
        band: IntArray,
    )
}

internal class ArrayRows(
    private val pixels: IntArray,
    private val width: Int,
) : PageRows {
    override fun read(
        row: Int,
        rows: Int,
        band: IntArray,
    ) {
        pixels.copyInto(band, 0, row * width, (row + rows) * width)
    }

    override fun write(
        row: Int,
        rows: Int,
        band: IntArray,
    ) {
        band.copyInto(pixels, row * width, 0, rows * width)
    }
}

internal class BitmapRows(
    private val bitmap: Bitmap,
) : PageRows {
    override fun read(
        row: Int,
        rows: Int,
        band: IntArray,
    ) = bitmap.getPixels(band, 0, bitmap.width, 0, row, bitmap.width, rows)

    override fun write(
        row: Int,
        rows: Int,
        band: IntArray,
    ) = bitmap.setPixels(band, 0, bitmap.width, 0, row, bitmap.width, rows)
}

/**
 * Puts the tiles of the further shots into a page of [width] x [height] pixels. One donor photo is
 * decoded at a time, and only the part under its tiles.
 */
internal fun ShotPlan.blendInto(
    page: PageRows,
    width: Int,
    height: Int,
    check: () -> Unit,
) {
    val blend = blend ?: return
    for (shot in blend.shots) {
        val donor = donors[shot - 1] ?: continue
        val window = blend.window(shot)
        val area = PageArea(donor.area.map, straight = false, window)
        val from = floor(window.top * height).toInt().coerceIn(0, height - 1)
        val to = ceil(window.bottom * height).toInt().coerceIn(from + 1, height)
        withPagePixels(donor.photo, area, density(donor, width), width, height) { resampler ->
            val own = IntArray(width * minOf(MERGE_BAND_ROWS, to - from))
            val other = IntArray(own.size)
            for (row in from until to step MERGE_BAND_ROWS) {
                check()
                val rows = minOf(MERGE_BAND_ROWS, to - row)
                resampler.fill(row, rows, other)
                page.read(row, rows, own)
                blend.apply(shot, own, other, width, height, row, rows)
                page.write(row, rows, own)
            }
        }
    }
}
