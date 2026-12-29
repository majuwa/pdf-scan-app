package de.majuwa.android.pdfscan.imaging

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

private const val MM_PER_INCH = 25.4
private const val MAX_DPI = 300.0
private const val MAX_PIXELS = 12_000_000.0

/** Segments per edge for its length. */
private const val LENGTH_STEPS = 64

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
        /** The output size for [outline] (already turned); see the other [of]. */
        fun of(
            outline: Quad,
            photoWidth: Int,
            photoHeight: Int,
            format: PageFormat,
        ): PageSize = of(outline.area(), photoWidth, photoHeight, format)

        /**
         * The output size for [area] (already turned) in a photo of [photoWidth] x [photoHeight]
         * upright pixels. The arc lengths of its edges count. Both axes get the same resolution, and
         * neither enlarges the photo.
         */
        fun of(
            area: PageArea,
            photoWidth: Int,
            photoHeight: Int,
            format: PageFormat,
        ): PageSize {
            val out = DoubleArray(2)

            /** The length in pixels of the line that [at] draws over the page. */
            fun length(at: (Double) -> Pair<Double, Double>): Double {
                var total = 0.0
                var x = 0.0
                var y = 0.0
                for (step in 0..LENGTH_STEPS) {
                    val (u, v) = at(step.toDouble() / LENGTH_STEPS)
                    area.map.map(u, v, out)
                    if (step > 0) total += hypot(out[0] * photoWidth - x, out[1] * photoHeight - y)
                    x = out[0] * photoWidth
                    y = out[1] * photoHeight
                }
                return total
            }

            val top = length { it to 0.0 }
            val bottom = length { it to 1.0 }
            val left = length { 0.0 to it }
            val right = length { 1.0 to it }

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
