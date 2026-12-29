package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import de.majuwa.android.pdfscan.text.PageText

/** Reads the words of a rendered page on the device. */
interface OcrEngine {
    /** Returns once no earlier recognition holds a bitmap. Throws [OcrException]. */
    suspend fun awaitIdle()

    /** Returns once no earlier recognition holds a bitmap, or after a few seconds although one still does. */
    suspend fun waitBriefly()

    /**
     * Reads the words of [bitmap] and takes it over: the engine recycles it when recognition no
     * longer needs it, also after a failure or a cancel. Throws [OcrException]; can be cancelled.
     */
    suspend fun read(bitmap: Bitmap): PageText
}
