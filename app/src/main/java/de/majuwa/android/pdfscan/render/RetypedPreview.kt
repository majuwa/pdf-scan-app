package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import androidx.core.graphics.scale
import de.majuwa.android.pdfscan.pdf.TrueTypeFont
import de.majuwa.android.pdfscan.text.SetPage
import java.nio.ByteBuffer
import kotlin.math.roundToInt

private const val OPAQUE = 0xFF shl 24

/** The font of retyped words for the screen, the same file as in the PDF. */
private val typeface: Typeface by lazy {
    val bytes = TrueTypeFont.visibleFontBytes()
    val buffer = ByteBuffer.allocateDirect(bytes.size)
    buffer.put(bytes).flip()
    val family = FontFamily.Builder(Font.Builder(buffer).build()).build()
    Typeface.CustomFallbackBuilder(family).build()
}

/**
 * Draws the retyped words of [set] onto [bitmap], the painted picture of the page, as the PDF shows
 * them: the same font and places, without kerning and ligatures.
 */
fun drawRetyped(
    bitmap: Bitmap,
    set: SetPage,
) {
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    paint.typeface = typeface
    paint.fontFeatureSettings = "'kern' 0, 'liga' 0"
    set.lines.forEach { line ->
        line.words.forEach { word ->
            val face = word.face ?: return@forEach
            paint.textSize = (face.size * bitmap.height).toFloat()
            paint.textScaleX = face.stretch.toFloat()
            paint.color = OPAQUE or face.colour
            canvas.drawText(
                TrueTypeFont.visible.normalise(word.word.text),
                (word.left * bitmap.width).toFloat(),
                (word.baseline * bitmap.height).toFloat(),
                paint,
            )
        }
    }
}

/** [bitmap] with a longer side of at most [maxEdge] pixels; a larger one is released. */
fun scaledDown(
    bitmap: Bitmap,
    maxEdge: Int,
): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxEdge) return bitmap
    val factor = maxEdge.toDouble() / longest
    val width = (bitmap.width * factor).roundToInt().coerceAtLeast(1)
    val height = (bitmap.height * factor).roundToInt().coerceAtLeast(1)
    return bitmap.scale(width, height).also { bitmap.recycle() }
}
