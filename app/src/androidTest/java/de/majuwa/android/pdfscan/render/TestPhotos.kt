package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import java.io.File
import kotlin.math.abs

/** Generated photos for the device tests. */
internal object TestPhotos {
    val RED = Color.rgb(220, 30, 30)
    val GREEN = Color.rgb(30, 200, 30)
    val BLUE = Color.rgb(30, 30, 220)
    val YELLOW = Color.rgb(230, 230, 40)

    fun file(name: String): File = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, name)

    /** An upright picture with a different colour in each quarter. */
    fun quarters(
        width: Int = 600,
        height: Int = 400,
    ): Bitmap {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val x = width / 2f
        val y = height / 2f

        fun fill(
            left: Float,
            top: Float,
            colour: Int,
        ) {
            paint.color = colour
            canvas.drawRect(left, top, left + x, top + y, paint)
        }
        fill(0f, 0f, RED)
        fill(x, 0f, GREEN)
        fill(0f, y, BLUE)
        fill(x, y, YELLOW)
        return bitmap
    }

    /**
     * Writes [upright] as a JPEG that stores the pixels in the way of the EXIF [orientation], so
     * that a viewer shows [upright] again.
     */
    fun writeJpeg(
        upright: Bitmap,
        name: String,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
        gps: Boolean = false,
    ): File {
        // The inverse of what the viewer does for this orientation.
        val toStored =
            Matrix().apply {
                when (orientation) {
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                        setScale(-1f, 1f)
                    }

                    ExifInterface.ORIENTATION_ROTATE_180 -> {
                        setRotate(180f)
                    }

                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                        setScale(1f, -1f)
                    }

                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        setRotate(90f)
                        postScale(-1f, 1f)
                    }

                    ExifInterface.ORIENTATION_ROTATE_90 -> {
                        setRotate(-90f)
                    }

                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        setRotate(-90f)
                        postScale(-1f, 1f)
                    }

                    ExifInterface.ORIENTATION_ROTATE_270 -> {
                        setRotate(90f)
                    }
                }
            }
        val stored = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, toStored, false)
        val file = file(name)
        file.outputStream().use { assertTrue(stored.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            if (gps) setLatLong(48.137, 11.575)
            saveAttributes()
        }
        return file
    }

    fun assertColour(
        message: String,
        expected: Int,
        actual: Int,
        tolerance: Int = 25,
    ) {
        val close =
            abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
                abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
                abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("$message: expected ${Integer.toHexString(expected)}, was ${Integer.toHexString(actual)}", close)
    }
}
