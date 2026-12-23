package de.majuwa.android.pdfscan.imaging

import de.majuwa.android.pdfscan.imaging.PaperThresholds as Limits

/** How the paper white was modelled. */
enum class CorrectionModel {
    /** Too little paper; colours stay unchanged. */
    NONE,

    /** One correction for the whole page. */
    UNIFORM,

    /** Light that changes evenly across the page. */
    PLANE,

    /** Light that changes in a curve across the page. */
    CURVED,
}

/**
 * The colour of blank paper at every point of a page, as a function of page fractions,
 * so that it applies to any output size.
 */
class PaperField internal constructor(
    val model: CorrectionModel,
    private val coefficients: List<DoubleArray>,
    private val lower: DoubleArray,
    private val upper: DoubleArray,
) {
    /** The paper value (0..1) of [channel] (0 red, 1 green, 2 blue) at page position [u], [v]. */
    fun valueAt(
        u: Double,
        v: Double,
        channel: Int,
    ): Double = clamp(evaluate(coefficients[channel], basis(u, v)), channel)

    private fun clamp(
        value: Double,
        channel: Int,
    ): Double = value.coerceIn(lower[channel], upper[channel])

    /**
     * Corrects the rows [firstRow] until `firstRow + rowCount` of a page of [pageWidth] x [pageHeight]
     * pixels in place; [pixels] starts with the first of these rows.
     */
    fun apply(
        pixels: IntArray,
        pageWidth: Int,
        pageHeight: Int,
        firstRow: Int,
        rowCount: Int,
    ) {
        if (model == CorrectionModel.NONE) return
        require(pixels.size >= pageWidth * rowCount) { "Band too small" }
        // Along one row the field is a0 + a1·u + a2·u².
        val rows = Array(CHANNELS) { DoubleArray(ROW_TERMS) }
        for (row in 0 until rowCount) {
            val v = (firstRow + row + 0.5) / pageHeight
            for (channel in 0 until CHANNELS) {
                val c = coefficients[channel]
                rows[channel][0] = c[0] + c[2] * v + c[5] * v * v
                rows[channel][1] = c[1] + c[4] * v
                rows[channel][2] = c[3]
            }
            for (x in 0 until pageWidth) {
                val u = (x + 0.5) / pageWidth
                val i = row * pageWidth + x
                val pixel = pixels[i]
                pixels[i] =
                    opaque(
                        corrected(red(pixel), rows[0], u, 0),
                        corrected(green(pixel), rows[1], u, 1),
                        corrected(blue(pixel), rows[2], u, 2),
                    )
            }
        }
    }

    private fun corrected(
        value: Int,
        row: DoubleArray,
        u: Double,
        channel: Int,
    ): Int {
        val field = clamp(row[0] + (row[1] + row[2] * u) * u, channel)
        return (value / field * Limits.PAPER_LEVEL + 0.5).toInt().coerceAtMost(CHANNEL_MAX)
    }

    private companion object {
        const val ROW_TERMS = 3
    }
}
