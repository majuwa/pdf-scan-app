package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

private const val JPEG_QUALITY = 85

/** Encodes a rendered page. A bitmap carries no metadata, so none of the photo gets into the file. */
fun encodeJpeg(bitmap: Bitmap): ByteArray {
    val output = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) { "JPEG encoding failed" }
    return output.toByteArray()
}
