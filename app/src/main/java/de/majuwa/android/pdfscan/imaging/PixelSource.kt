package de.majuwa.android.pdfscan.imaging

/** An image whose pixels (ARGB) can be copied out one rectangle at a time. */
interface PixelSource {
    val width: Int
    val height: Int

    /** Copies the rectangle row by row into [destination], starting at index 0. */
    fun read(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        destination: IntArray,
    )
}

/** A [PixelSource] backed by an array of [width] x [height] pixels. */
class IntArrayPixelSource(
    private val pixels: IntArray,
    override val width: Int,
    override val height: Int,
) : PixelSource {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "Size does not match the pixels" }
    }

    override fun read(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        destination: IntArray,
    ) {
        require(left >= 0 && top >= 0 && left + width <= this.width && top + height <= this.height) {
            "Rectangle outside the image"
        }
        for (row in 0 until height) {
            val start = (top + row) * this.width + left
            pixels.copyInto(destination, row * width, start, start + width)
        }
    }
}
