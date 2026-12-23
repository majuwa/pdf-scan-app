package de.majuwa.android.pdfscan.imaging

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

private const val MM_PER_INCH = 25.4
private const val MAX_DPI = 300.0
private const val MAX_PIXELS = 12_000_000.0

/** Guards [floor] against results such as 2399.9999999. */
private const val ROUNDING_SLACK = 1e-6

/** Physical size and pixel size of one output page. */
data class PageSize(
    val widthMm: Double,
    val heightMm: Double,
    val widthPx: Int,
    val heightPx: Int,
    val dpi: Double,
    /** The resolution of the photo on the axis with the fewer pixels; [dpi] is never above it. */
    val sourceDpi: Double,
) {
    companion object {
        /**
         * The output size for [outline] (already turned) in a photo of [photoWidth] x [photoHeight]
         * upright pixels. Both axes get the same resolution, and neither enlarges the photo.
         */
        fun of(
            outline: Quad,
            photoWidth: Int,
            photoHeight: Int,
            format: PageFormat,
        ): PageSize {
            fun length(
                a: Point,
                b: Point,
            ) = hypot((b.x - a.x) * photoWidth, (b.y - a.y) * photoHeight)

            val top = length(outline.topLeft, outline.topRight)
            val bottom = length(outline.bottomLeft, outline.bottomRight)
            val left = length(outline.topLeft, outline.bottomLeft)
            val right = length(outline.topRight, outline.bottomRight)

            val landscape = top + bottom > left + right
            val widthMm = if (landscape) format.longMm else format.shortMm
            val heightMm = if (landscape) format.shortMm else format.longMm
            val widthInches = widthMm / MM_PER_INCH
            val heightInches = heightMm / MM_PER_INCH

            val sourceDpi = minOf(maxOf(top, bottom) / widthInches, maxOf(left, right) / heightInches)
            val dpi =
                minOf(
                    sourceDpi,
                    MAX_DPI,
                    sqrt(MAX_PIXELS / (widthInches * heightInches)),
                )

            fun pixels(inches: Double) = floor(inches * dpi + ROUNDING_SLACK).toInt().coerceAtLeast(1)

            return PageSize(widthMm, heightMm, pixels(widthInches), pixels(heightInches), dpi, sourceDpi)
        }
    }
}
