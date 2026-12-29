package de.majuwa.android.pdfscan.camera

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import de.majuwa.android.pdfscan.imaging.FrameCheck
import de.majuwa.android.pdfscan.imaging.FrameState
import de.majuwa.android.pdfscan.imaging.LumaFrame
import java.nio.ByteBuffer
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** How long at least lies between two checks of the picture. */
internal val CHECK_INTERVAL = 250.milliseconds

/**
 * Copies the plane of [width] x [height] values that begins at the position of [buffer] into [into],
 * without the padding of its rows and the gaps between its pixels.
 */
internal fun copyPlane(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    into: ByteArray,
) {
    val source = buffer.duplicate()
    val start = source.position()
    for (row in 0 until height) {
        val from = start + row * rowStride
        if (pixelStride == 1) {
            source.position(from)
            source.get(into, row * width, width)
        } else {
            for (column in 0 until width) into[row * width + column] = source.get(from + column * pixelStride)
        }
    }
}

/** Checks the brightness of some of the frames for faults. Runs on one thread. */
internal class FrameReader(
    private val onState: (FrameState) -> Unit,
) : ImageAnalysis.Analyzer {
    private var values = ByteArray(0)
    private var checked: TimeSource.Monotonic.ValueTimeMark? = null

    override fun analyze(image: ImageProxy) {
        try {
            val last = checked
            if (last != null && last.elapsedNow() < CHECK_INTERVAL) return
            checked = TimeSource.Monotonic.markNow()
            val size = image.width * image.height
            if (values.size != size) values = ByteArray(size)
            val luma = image.planes[0]
            copyPlane(luma.buffer, image.width, image.height, luma.rowStride, luma.pixelStride, values)
            onState(FrameCheck.check(LumaFrame(values, image.width, image.height)))
        } finally {
            // The camera sends no further frame before this one is closed.
            image.close()
        }
    }
}
