package de.majuwa.android.pdfscan.imaging

private const val BYTE_MASK = 0xFF

/** A greyscale picture, one byte per pixel, row by row. */
class LumaPicture(
    val values: ByteArray,
    val width: Int,
    val height: Int,
) {
    init {
        require(width > 0 && height > 0 && values.size == width * height) { "Size does not match the pixels" }
    }

    operator fun get(
        x: Int,
        y: Int,
    ): Int = values[y * width + x].toInt() and BYTE_MASK

    /** The bilinear value at [x], [y], where 0 is the middle of the first pixel; edges repeat. */
    fun sample(
        x: Double,
        y: Double,
    ): Double {
        val cx = x.coerceIn(0.0, width - 1.0)
        val cy = y.coerceIn(0.0, height - 1.0)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val fx = cx - x0
        val above = get(x0, y0) + (get(x1, y0) - get(x0, y0)) * fx
        val below = get(x0, y1) + (get(x1, y1) - get(x0, y1)) * fx
        return above + (below - above) * (cy - y0)
    }

    /** Half the size, each pixel the mean of four. */
    fun half(): LumaPicture {
        val halfWidth = maxOf(1, width / 2)
        val halfHeight = maxOf(1, height / 2)
        val out = ByteArray(halfWidth * halfHeight)
        for (y in 0 until halfHeight) {
            val below = minOf(2 * y + 1, height - 1)
            for (x in 0 until halfWidth) {
                val right = minOf(2 * x + 1, width - 1)
                val sum = get(2 * x, 2 * y) + get(right, 2 * y) + get(2 * x, below) + get(right, below)
                out[y * halfWidth + x] = ((sum + 2) / 4).toByte()
            }
        }
        return LumaPicture(out, halfWidth, halfHeight)
    }

    companion object {
        /** Writes the brightness of [count] ARGB [pixels] to [out], starting at [offset]. */
        fun convert(
            pixels: IntArray,
            count: Int,
            out: ByteArray,
            offset: Int,
        ) {
            for (i in 0 until count) {
                val pixel = pixels[i]
                out[offset + i] =
                    ((77 * red(pixel) + 150 * green(pixel) + 29 * blue(pixel)) shr Byte.SIZE_BITS).toByte()
            }
        }
    }
}
