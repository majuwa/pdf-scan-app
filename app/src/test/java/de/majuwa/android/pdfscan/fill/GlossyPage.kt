package de.majuwa.android.pdfscan.fill

import de.majuwa.android.pdfscan.imaging.GlareDetector
import de.majuwa.android.pdfscan.imaging.GlareMask
import de.majuwa.android.pdfscan.imaging.IntArrayPixelSource
import de.majuwa.android.pdfscan.imaging.PaperThresholds
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

private const val OPAQUE = 0xFF shl 24

/**
 * A generated page with an evenly graded tinted background, on which glare and print can be drawn.
 * [mask] marks the tiles around the spot unless the glare detector is asked.
 */
internal class GlossyPage(
    val width: Int = 1448,
    val height: Int = 2048,
) {
    val pixels = IntArray(width * height) { background(it % width, it / width) }

    fun background(
        x: Int,
        y: Int,
    ): Int = colour(0.55 + 0.1 * x / width, 0.65 + 0.1 * y / height, 0.8 + 0.05 * x / width)

    /** Adds light: fully washed out up to [core] pixels from the centre, gone from [edge] on. */
    fun glare(
        x: Int,
        y: Int,
        core: Int = 30,
        edge: Int = 130,
    ) = paint(x, y, edge) { dx, dy, old ->
        val t = ((edge - hypot(dx.toDouble(), dy.toDouble())) / (edge - core)).coerceIn(0.0, 1.0)
        val weight = t * t * (3 - 2 * t)
        val values = DoubleArray(3) { channel(old, it) }
        colour(
            values[0] + (1 - values[0]) * weight,
            values[1] + (1 - values[1]) * weight,
            values[2] + (1 - values[2]) * weight,
        )
    }

    /** Puts print of [grey] into a rectangle, or lowers what is there by [fade]. */
    fun rectangle(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        grey: Double? = null,
        fade: Double = 0.0,
    ) {
        for (y in top until top + height) {
            for (x in left until left + width) {
                val old = pixels[y * this.width + x]
                pixels[y * this.width + x] =
                    if (grey != null) {
                        colour(grey, grey, grey)
                    } else {
                        colour(channel(old, 0) - fade, channel(old, 1) - fade, channel(old, 2) - fade)
                    }
            }
        }
    }

    fun noise(amount: Double) {
        val random = Random(1)
        pixels.indices.forEach {
            val shift = (random.nextDouble() - 0.5) * 2 * amount
            val old = pixels[it]
            pixels[it] = colour(channel(old, 0) + shift, channel(old, 1) + shift, channel(old, 2) + shift)
        }
    }

    /** The mask of the tiles within [radius] pixels of the centre, as the detector would mark them. */
    fun mask(
        x: Int,
        y: Int,
        radius: Int,
        judged: Boolean = true,
    ): GlareMask {
        val maskWidth = width / 2
        val maskHeight = height / 2
        val columns = maskWidth / PaperThresholds.TILE_SIZE
        val rows = maskHeight / PaperThresholds.TILE_SIZE
        val tiles =
            BooleanArray(columns * rows) {
                val centreX = (it % columns + 0.5) * PaperThresholds.TILE_SIZE * 2
                val centreY = (it / columns + 0.5) * PaperThresholds.TILE_SIZE * 2
                hypot(centreX - x, centreY - y) <= radius
            }
        return GlareMask(maskWidth, maskHeight, columns, rows, tiles, judged)
    }

    /** The mask that the glare detector finds in the page reduced to half. */
    fun detected(): GlareMask {
        val small = IntArray(width / 2 * (height / 2)) { pixels[it / (width / 2) * 2 * width + it % (width / 2) * 2] }
        return GlareDetector.detect(small, width / 2, height / 2)
    }

    fun candidates(mask: GlareMask): List<FillPatch> =
        BackgroundFill.candidates(IntArrayPixelSource(pixels, width, height), mask)

    private fun paint(
        x: Int,
        y: Int,
        radius: Int,
        change: (Int, Int, Int) -> Int,
    ) {
        for (row in maxOf(0, y - radius)..minOf(height - 1, y + radius)) {
            for (column in maxOf(0, x - radius)..minOf(width - 1, x + radius)) {
                pixels[row * width + column] = change(column - x, row - y, pixels[row * width + column])
            }
        }
    }
}

internal fun channel(
    argb: Int,
    channel: Int,
): Double = (argb shr (16 - 8 * channel) and 0xFF) / 255.0

internal fun colour(
    red: Double,
    green: Double,
    blue: Double,
): Int {
    fun byte(value: Double) = (value.coerceIn(0.0, 1.0) * 255).roundToInt()
    return OPAQUE or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)
}
