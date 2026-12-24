package de.majuwa.android.pdfscan.imaging

/** Columns handled at once, so that the copied source rectangle stays small for tilted pages. */
private const val CHUNK_WIDTH = 256

/**
 * Fills an output page of [width] x [height] pixels from [source] with bilinear sampling.
 * [map] returns fractions of the source image. Positions outside it repeat the edge pixels.
 * Not safe for concurrent use.
 */
class Resampler(
    private val source: PixelSource,
    private val map: PageMap,
    private val width: Int,
    private val height: Int,
) {
    private val point = DoubleArray(2)
    private var xs = DoubleArray(0)
    private var ys = DoubleArray(0)
    private var pixels = IntArray(0)

    /** Writes the rows [firstRow] until `firstRow + rowCount` to the start of [out]. */
    fun fill(
        firstRow: Int,
        rowCount: Int,
        out: IntArray,
    ) {
        require(firstRow >= 0 && rowCount > 0 && firstRow + rowCount <= height) { "Rows outside the page" }
        require(out.size >= width * rowCount) { "Output too small" }
        for (left in 0 until width step CHUNK_WIDTH) {
            fillChunk(left, minOf(CHUNK_WIDTH, width - left), firstRow, rowCount, out)
        }
    }

    private fun fillChunk(
        left: Int,
        columns: Int,
        firstRow: Int,
        rowCount: Int,
        out: IntArray,
    ) {
        val count = columns * rowCount
        if (xs.size < count) {
            xs = DoubleArray(count)
            ys = DoubleArray(count)
        }
        locate(left, columns, firstRow, rowCount)

        var minX = xs[0]
        var maxX = xs[0]
        var minY = ys[0]
        var maxY = ys[0]
        for (i in 1 until count) {
            minX = minOf(minX, xs[i])
            maxX = maxOf(maxX, xs[i])
            minY = minOf(minY, ys[i])
            maxY = maxOf(maxY, ys[i])
        }
        val boxLeft = minX.toInt()
        val boxTop = minY.toInt()
        val boxWidth = minOf(maxX.toInt() + 1, source.width - 1) - boxLeft + 1
        val boxHeight = minOf(maxY.toInt() + 1, source.height - 1) - boxTop + 1
        if (pixels.size < boxWidth * boxHeight) pixels = IntArray(boxWidth * boxHeight)
        source.read(boxLeft, boxTop, boxWidth, boxHeight, pixels)

        for (row in 0 until rowCount) {
            for (column in 0 until columns) {
                val i = row * columns + column
                out[row * width + left + column] = sample(xs[i] - boxLeft, ys[i] - boxTop, boxWidth, boxHeight)
            }
        }
    }

    /** Stores the source pixel position of every output pixel of the chunk, kept inside the source. */
    private fun locate(
        left: Int,
        columns: Int,
        firstRow: Int,
        rowCount: Int,
    ) {
        val lastX = (source.width - 1).toDouble()
        val lastY = (source.height - 1).toDouble()
        for (row in 0 until rowCount) {
            val v = (firstRow + row + 0.5) / height
            for (column in 0 until columns) {
                map.map((left + column + 0.5) / width, v, point)
                val i = row * columns + column
                xs[i] = (point[0] * source.width - 0.5).coerceIn(0.0, lastX)
                ys[i] = (point[1] * source.height - 0.5).coerceIn(0.0, lastY)
            }
        }
    }

    private fun sample(
        x: Double,
        y: Double,
        boxWidth: Int,
        boxHeight: Int,
    ): Int {
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = minOf(x0 + 1, boxWidth - 1)
        val y1 = minOf(y0 + 1, boxHeight - 1)
        val fx = x - x0
        val fy = y - y0
        var p00 = pixels[y0 * boxWidth + x0]
        var p10 = pixels[y0 * boxWidth + x1]
        var p01 = pixels[y1 * boxWidth + x0]
        var p11 = pixels[y1 * boxWidth + x1]
        // Only images such as PNGs have transparency. A page is opaque, so it shows white.
        if (p00 and p10 and p01 and p11 and OPAQUE != OPAQUE) {
            p00 = onWhite(p00)
            p10 = onWhite(p10)
            p01 = onWhite(p01)
            p11 = onWhite(p11)
        }

        fun mix(
            c00: Int,
            c10: Int,
            c01: Int,
            c11: Int,
        ): Int {
            val above = c00 + (c10 - c00) * fx
            val below = c01 + (c11 - c01) * fx
            return (above + (below - above) * fy + 0.5).toInt()
        }

        return opaque(
            mix(red(p00), red(p10), red(p01), red(p11)),
            mix(green(p00), green(p10), green(p01), green(p11)),
            mix(blue(p00), blue(p10), blue(p01), blue(p11)),
        )
    }
}
