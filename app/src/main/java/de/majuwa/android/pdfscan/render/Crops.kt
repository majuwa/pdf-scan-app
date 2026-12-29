package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.PixelRect
import de.majuwa.android.pdfscan.llm.Raster
import de.majuwa.android.pdfscan.llm.Region
import de.majuwa.android.pdfscan.llm.RegionCrops
import de.majuwa.android.pdfscan.llm.Variant
import de.majuwa.android.pdfscan.llm.cropBounds
import de.majuwa.android.pdfscan.llm.pictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

private class Cut(
    val bounds: PixelRect,
    val pixels: Raster,
)

/**
 * The pictures of [regions] from a full-size rendering of [page] without colour correction, which
 * would clip faint text under glare. The bitmap of the page is released before this returns.
 */
suspend fun PageRenderer.crops(
    photo: File,
    page: Page,
    format: PageFormat,
    regions: List<Region>,
): List<RegionCrops> =
    withContext(Dispatchers.Default) {
        val rendered = render(photo, page.copy(correction = false, reduceGlare = false), format)
        val bitmap = rendered.bitmap
        val width = bitmap.width
        val height = bitmap.height
        val cuts =
            try {
                regions.map { region ->
                    Variant.entries.map { bitmap.cut(cropBounds(region, it, width, height)) }
                }
            } finally {
                bitmap.recycle()
            }
        regions.zip(cuts) { region, variants ->
            val (first, second) =
                Variant.entries.zip(variants) { variant, cut ->
                    ensureActive()
                    val (colour, grey) = pictures(cut.pixels, cut.bounds, region, variant, width, height)
                    listOf(colour.jpeg(), grey.jpeg())
                }
            RegionCrops(first, second)
        }
    }

private fun Bitmap.cut(bounds: PixelRect): Cut {
    val pixels = IntArray(bounds.width * bounds.height)
    getPixels(pixels, 0, bounds.width, bounds.left, bounds.top, bounds.width, bounds.height)
    return Cut(bounds, Raster(pixels, bounds.width, bounds.height))
}

private fun Raster.jpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    return try {
        encodeJpeg(bitmap)
    } finally {
        bitmap.recycle()
    }
}
