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

    override suspend fun read(bitmap: Bitmap): PageText {
        val width = bitmap.width
        val height = bitmap.height
        if (width < MIN_EDGE || height < MIN_EDGE) {
            bitmap.recycle()
            return PageText()
        }
        return slot.run(release = bitmap::recycle) { done ->
            try {
                recognizer
                    .process(InputImage.fromBitmap(bitmap, 0))
                    // Not on the main thread, which is the default.
                    .addOnCompleteListener(Executor { it.run() }) { task ->
                        val failure = task.exception
                        done(
                            when {
                                task.isSuccessful -> Result.success(task.result.toPageText(width, height))
                                else -> Result.failure(failure ?: OcrException("Recognition was cancelled"))
                            },
                        )
                    }
            } catch (e: IllegalStateException) {
                throw OcrException("Recognition could not start", e)
            } catch (e: IllegalArgumentException) {
                throw OcrException("Recognition could not start", e)
            }
        }
    }
}

private fun Text.toPageText(
    width: Int,
    height: Int,
): PageText =
    PageText(
        textBlocks.flatMap { it.lines }.map { line ->
            TextLine(
                line.elements.mapNotNull { element ->
                    element.boundingBox?.let { Word(element.text, it.fractions(width, height), element.confidence) }
                },
            )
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
