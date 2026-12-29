package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import java.util.concurrent.Executor

/** ML Kit refuses smaller pictures; nothing in them could be read anyway. */
private const val MIN_EDGE = 32

/** Recognition of Latin script with the model that is part of the app. */
class MlKitOcrEngine : OcrEngine {
    private val slot = OcrSlot()

    // Created on first use: it loads the native library.
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun awaitIdle() = slot.awaitIdle()

    override suspend fun waitBriefly() = slot.waitBriefly()

    override suspend fun read(bitmap: Bitmap): PageText {
        val width = bitmap.width
        val height = bitmap.height
        if (width < MIN_EDGE || height < MIN_EDGE) {
            bitmap.recycle()
            return PageText()
        }
        // The slot turns what is thrown here into an OcrException and frees the bitmap.
        return slot.run(release = bitmap::recycle) { done ->
            recognizer
                .process(InputImage.fromBitmap(bitmap, 0))
                // Not on the main thread, which is the default.
                .addOnCompleteListener(Executor { it.run() }) { task ->
                    // Always reports the end, also when reading the result throws: else the slot stays taken.
                    done(
                        runCatching {
                            if (!task.isSuccessful) throw task.exception ?: OcrException("Recognition was cancelled")
                            task.result.toPageText(width, height)
                        },
                    )
                }
        }
    }
}

private fun Text.toPageText(
    width: Int,
    height: Int,
): PageText =
    PageText(
        textBlocks.flatMapIndexed { block, textBlock ->
            textBlock.lines.map { line ->
                TextLine(
                    line.elements.mapNotNull { element ->
                        element.boundingBox?.let { Word(element.text, it.fractions(width, height), element.confidence) }
                    },
                    block,
                )
            }
        },
    )

private fun Rect.fractions(
    width: Int,
    height: Int,
) = Box(
    (left.toDouble() / width).coerceIn(0.0, 1.0),
    (top.toDouble() / height).coerceIn(0.0, 1.0),
    (right.toDouble() / width).coerceIn(0.0, 1.0),
    (bottom.toDouble() / height).coerceIn(0.0, 1.0),
)
