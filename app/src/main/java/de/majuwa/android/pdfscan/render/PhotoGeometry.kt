package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.imaging.PageArea
import de.majuwa.android.pdfscan.imaging.PageMap
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.area
import kotlin.math.ceil
import kotlin.math.floor

/** Largest number of pixels decoded from a photo. */
internal const val MAX_DECODED_PIXELS = 24_000_000L

/** Guards the power of two against ratios such as 1.9999999. */
private const val RATIO_SLACK = 1e-6

/**
 * How the stored pixels of a photo relate to the upright picture, one entry per EXIF orientation.
 * Orientation is applied to coordinates, so no turned copy of the pixels is needed.
 */
enum class Orientation(
    val exif: Int,
    val swapsSides: Boolean,
) {
    NORMAL(1, false),
    FLIP_HORIZONTAL(2, false),
    ROTATE_180(3, false),
    FLIP_VERTICAL(4, false),
    TRANSPOSE(5, true),
    ROTATE_90(6, true),
    TRANSVERSE(7, true),
    ROTATE_270(8, true),
    ;

    /** Writes the stored position of the upright position [x], [y], all as fractions, to [out]. */
    fun toStored(
        x: Double,
        y: Double,
        out: DoubleArray,
    ) {
        val (storedX, storedY) =
            when (this) {
                NORMAL -> x to y
                FLIP_HORIZONTAL -> 1 - x to y
                ROTATE_180 -> 1 - x to 1 - y
                FLIP_VERTICAL -> x to 1 - y
                TRANSPOSE -> y to x
                ROTATE_90 -> y to 1 - x
                TRANSVERSE -> 1 - y to 1 - x
                ROTATE_270 -> 1 - y to x
            }
        out[0] = storedX
        out[1] = storedY
    }

    fun toStored(point: Point): Point {
        val out = DoubleArray(2)
        toStored(point.x, point.y, out)
        return Point(out[0], out[1])
    }

    companion object {
        /** A missing or unknown value means upright. */
        fun fromExif(value: Int): Orientation = entries.firstOrNull { it.exif == value } ?: NORMAL
    }
}

/** A rectangle of stored pixels; [right] and [bottom] are outside it. */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    /** This rectangle grown to multiples of [step] within an image of [imageWidth] x [imageHeight]. */
    fun aligned(
        step: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): PixelRect =
        PixelRect(
            left / step * step,
            top / step * step,
            minOf((right + step - 1) / step * step, imageWidth),
            minOf((bottom + step - 1) / step * step, imageHeight),
        )
}

/**
 * The stored pixels that hold the upright [outline], with one pixel around it for the sampling.
 * [storedWidth] and [storedHeight] are the size of the stored image.
 */
fun storedRegion(
    outline: Quad,
    orientation: Orientation,
    storedWidth: Int,
    storedHeight: Int,
): PixelRect = storedRegion(outline.area(), orientation, storedWidth, storedHeight)

/** The stored pixels that hold the whole upright [area], also where its edges are curved. */
fun storedRegion(
    area: PageArea,
    orientation: Orientation,
    storedWidth: Int,
    storedHeight: Int,
): PixelRect {
    val corners = area.covering().map(orientation::toStored)
    return PixelRect(
        (floor(corners.minOf { it.x } * storedWidth).toInt() - 1).coerceIn(0, storedWidth - 1),
        (floor(corners.minOf { it.y } * storedHeight).toInt() - 1).coerceIn(0, storedHeight - 1),
        (ceil(corners.maxOf { it.x } * storedWidth).toInt() + 1).coerceIn(1, storedWidth),
        (ceil(corners.maxOf { it.y } * storedHeight).toInt() + 1).coerceIn(1, storedHeight),
    )
}

/**
 * The power of two by which a region of [width] x [height] pixels is reduced while decoding: the
 * largest one that keeps the output resolution, where [sourcePerOutput] is the photo resolution
 * divided by the output resolution on the axis that sets the dpi. It is doubled further while the
 * result would have more than [MAX_DECODED_PIXELS].
 */
fun sampleSize(
    sourcePerOutput: Double,
    width: Int,
    height: Int,
): Int {
    var size = 1
    while (size * 2 <= sourcePerOutput + RATIO_SLACK) size *= 2
    while (width.toLong() * height > MAX_DECODED_PIXELS * size * size) size *= 2
    return size
}

/** Turns [page], which points into the upright photo, into a map into the decoded [region]. */
class RegionMap(
    private val page: PageMap,
    private val orientation: Orientation,
    private val storedWidth: Int,
    private val storedHeight: Int,
    private val region: PixelRect,
) : PageMap {
    override fun map(
        u: Double,
        v: Double,
        out: DoubleArray,
    ) {
        page.map(u, v, out)
        orientation.toStored(out[0], out[1], out)
        out[0] = (out[0] * storedWidth - region.left) / region.width
        out[1] = (out[1] * storedHeight - region.top) / region.height
    }
}
