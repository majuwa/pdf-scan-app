package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import de.majuwa.android.pdfscan.imaging.PageArea
import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.imaging.Resampler

/** Decodes the region that [area] needs and releases it after [use]. */
internal inline fun <T> withPagePixels(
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

internal class BitmapPixelSource(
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
