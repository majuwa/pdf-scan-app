package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ColorSpace
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException

/** The file is empty, damaged or not an image that can be decoded by region. */
class UnreadablePhotoException(
    file: File,
    cause: Throwable? = null,
) : IOException("The photo ${file.name} cannot be read", cause)

/** A photo file whose header was read. Sizes are in pixels. */
data class Photo(
    val file: File,
    val storedWidth: Int,
    val storedHeight: Int,
    val orientation: Orientation,
) {
    val uprightWidth: Int get() = if (orientation.swapsSides) storedHeight else storedWidth
    val uprightHeight: Int get() = if (orientation.swapsSides) storedWidth else storedHeight
}

/** Reads photos with [BitmapRegionDecoder], which never holds a second full image. */
object PhotoDecoder {
    /** Reads the header of [file]. Throws [UnreadablePhotoException]. */
    fun read(file: File): Photo =
        withDecoder(file) { decoder ->
            val exif =
                ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            Photo(file, decoder.width, decoder.height, Orientation.fromExif(exif))
        }

    /**
     * Decodes [region] of the stored pixels in sRGB, reduced by [sampleSize].
     * Throws [UnreadablePhotoException].
     */
    fun decode(
        photo: Photo,
        region: PixelRect,
        sampleSize: Int,
    ): Bitmap =
        withDecoder(photo.file) { decoder ->
            val options =
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                }
            val rect = Rect(region.left, region.top, region.right, region.bottom)
            decoder.decodeRegion(rect, options) ?: throw UnreadablePhotoException(photo.file)
        }

    private fun <T> withDecoder(
        file: File,
        use: (BitmapRegionDecoder) -> T,
    ): T {
        val decoder =
            try {
                BitmapRegionDecoder.newInstance(file.path)
            } catch (e: IOException) {
                throw UnreadablePhotoException(file, e)
            }
        return try {
            use(decoder)
        } finally {
            decoder.recycle()
        }
    }
}
