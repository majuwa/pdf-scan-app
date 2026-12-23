package de.majuwa.android.pdfscan.imaging

import kotlin.random.Random

/** Generated page images for the colour tests. */
internal class TestPage(
    val width: Int = 560,
    val height: Int = 784,
    paint: (u: Double, v: Double) -> DoubleArray,
) {
    val pixels =
        IntArray(width * height) {
            val colour = paint((it % width + 0.5) / width, (it / width + 0.5) / height)
            opaque(level(colour[0]), level(colour[1]), level(colour[2]))
        }

    private fun level(value: Double) = (value * CHANNEL_MAX + 0.5).toInt().coerceIn(0, CHANNEL_MAX)

    fun estimate(): PaperField = PaperEstimator.estimate(pixels, width, height)

    fun corrected(field: PaperField = estimate()): IntArray =
        pixels.copyOf().also { field.apply(it, width, height, 0, height) }

    /** The corrected red, green and blue (0..1) at a page position. */
    fun sample(
        result: IntArray,
        u: Double,
        v: Double,
    ): DoubleArray {
        val pixel = result[(v * height).toInt() * width + (u * width).toInt()]
        return doubleArrayOf(red(pixel) / 255.0, green(pixel) / 255.0, blue(pixel) / 255.0)
    }
}

internal val WARM = doubleArrayOf(0.85, 0.74, 0.6)

internal fun scaled(
    colour: DoubleArray,
    factor: Double,
) = DoubleArray(colour.size) { colour[it] * factor }

/** Dark strokes on every third line of paper. */
internal fun isInk(
    u: Double,
    v: Double,
): Boolean = (v * 784).toInt() % 28 < 6 && (u * 560).toInt() % 7 < 3

/**
 * A repeatable busy picture without flat areas. Like most printed photos it is darker than paper,
 * and it is seen in the same warm light.
 */
internal fun noise(): (Double, Double) -> DoubleArray {
    val random = Random(1)
    return { _, _ -> DoubleArray(3) { random.nextDouble() * 0.6 * WARM[it] } }
}
