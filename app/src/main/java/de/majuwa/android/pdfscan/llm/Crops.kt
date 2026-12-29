package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.imaging.CHANNEL_MAX
import de.majuwa.android.pdfscan.imaging.blue
import de.majuwa.android.pdfscan.imaging.green
import de.majuwa.android.pdfscan.imaging.opaque
import de.majuwa.android.pdfscan.imaging.red
import de.majuwa.android.pdfscan.text.Box
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MAX_EDGE = 2000
private const val MIN_EDGE = 200

/** A picture as ARGB pixels row by row. */
class Raster(
    val pixels: IntArray,
    val width: Int,
    val height: Int,
)

/** A rectangle of pixels of the rendered page. */
data class PixelRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/** How the pictures of a reading differ: never in the words that they show. */
enum class Variant(
    /** Around the area, as a part of its shorter side. */
    internal val margin: Double,
    internal val scale: Double,
    internal val clip: Double,
) {
    FIRST(0.04, 1.0, 6.0),
    SECOND(0.12, 0.8, 3.0),
}

/** The rectangle of a page of [width] x [height] pixels that the picture of [region] is cut from. */
fun cropBounds(
    region: Region,
    variant: Variant,
    width: Int,
    height: Int,
): PixelRect {
    val box = region.box
    val margin = minOf((box.right - box.left) * width, (box.bottom - box.top) * height) * variant.margin
    val left = floor(box.left * width - margin).toInt().coerceIn(0, width - 1)
    val top = floor(box.top * height - margin).toInt().coerceIn(0, height - 1)
    val right = ceil(box.right * width + margin).toInt().coerceIn(left + 1, width)
    val bottom = ceil(box.bottom * height + margin).toInt().coerceIn(top + 1, height)
    return PixelRect(left, top, right - left, bottom - top)
}

/**
 * The colour picture and the enhanced grey picture of [region]. [cut] holds the pixels of [bounds]
 * on a page of [width] x [height] pixels. Everything outside what is kept gets the paper colour.
 */
fun pictures(
    cut: Raster,
    bounds: PixelRect,
    region: Region,
    variant: Variant,
    width: Int,
    height: Int,
): Pair<Raster, Raster> {
    val mask = keptMask(region.keep, bounds, width, height)
    val paper = paperColour(cut.pixels, mask)
    val blanked = Raster(IntArray(cut.pixels.size) { if (mask[it]) cut.pixels[it] else paper }, cut.width, cut.height)
    val colour = padded(resized(blanked, variant.scale), paper)
    val channel = strongestChannel(cut.pixels, mask)
    val grey = IntArray(colour.pixels.size) { channel(colour.pixels[it]) }
    val enhanced = clahe(grey, colour.width, colour.height, variant.clip)
    val shaded = IntArray(enhanced.size) { opaque(enhanced[it], enhanced[it], enhanced[it]) }
    return colour to Raster(shaded, colour.width, colour.height)
}

private fun keptMask(
    keep: List<Box>,
    bounds: PixelRect,
    width: Int,
    height: Int,
): BooleanArray {
    val mask = BooleanArray(bounds.width * bounds.height)
    for (box in keep) {
        val left = (floor(box.left * width).toInt() - bounds.left).coerceIn(0, bounds.width)
        val right = (ceil(box.right * width).toInt() - bounds.left).coerceIn(left, bounds.width)
        val top = (floor(box.top * height).toInt() - bounds.top).coerceIn(0, bounds.height)
        val bottom = (ceil(box.bottom * height).toInt() - bounds.top).coerceIn(top, bounds.height)
        for (row in top until bottom) mask.fill(true, row * bounds.width + left, row * bounds.width + right)
    }
    return mask
}

private fun histogram(
    pixels: IntArray,
    mask: BooleanArray,
    value: (Int) -> Int,
): IntArray {
    val counts = IntArray(CHANNEL_MAX + 1)
    for (index in pixels.indices) if (mask[index]) counts[value(pixels[index])]++
    return counts
}

private fun percentile(
    counts: IntArray,
    part: Double,
): Int {
    val wanted = counts.sum() * part
    var seen = 0
    return counts.indices.firstOrNull {
        seen += counts[it]
        seen >= wanted && seen > 0
    } ?: CHANNEL_MAX
}

private val CHANNELS = listOf<(Int) -> Int>(::red, ::green, ::blue)

/** Most of a text area is paper, so a bright value of each channel is its colour. */
private fun paperColour(
    pixels: IntArray,
    mask: BooleanArray,
): Int {
    val (red, green, blue) = CHANNELS.map { percentile(histogram(pixels, mask, it), 0.75) }
    return opaque(red, green, blue)
}

/** The channel in which dark and light are furthest apart: other lamps give other glare colours. */
internal fun strongestChannel(
    pixels: IntArray,
    mask: BooleanArray,
): (Int) -> Int =
    CHANNELS.maxBy {
        val counts = histogram(pixels, mask, it)
        percentile(counts, 0.95) - percentile(counts, 0.05)
    }

/** Scaled so that the long edge is at most [MAX_EDGE] and, where that allows, both at least [MIN_EDGE]. */
private fun resized(
    source: Raster,
    scale: Double,
): Raster {
    val longest = maxOf(source.width, source.height)
    val shortest = minOf(source.width, source.height)
    val factor = maxOf(scale, MIN_EDGE.toDouble() / shortest).coerceAtMost(MAX_EDGE.toDouble() / longest)
    if (factor == 1.0) return source
    val width = (source.width * factor).roundToInt().coerceAtLeast(1)
    val height = (source.height * factor).roundToInt().coerceAtLeast(1)
    val output =
        IntArray(width * height) {
            sample(source, (it % width + 0.5) / factor - 0.5, (it / width + 0.5) / factor - 0.5)
        }
    return Raster(output, width, height)
}

private fun sample(
    source: Raster,
    x: Double,
    y: Double,
): Int {
    val left = floor(x).toInt().coerceIn(0, source.width - 1)
    val top = floor(y).toInt().coerceIn(0, source.height - 1)
    val right = (left + 1).coerceAtMost(source.width - 1)
    val bottom = (top + 1).coerceAtMost(source.height - 1)
    val alongX = (x - left).coerceIn(0.0, 1.0)
    val alongY = (y - top).coerceIn(0.0, 1.0)
    val (red, green, blue) =
        CHANNELS.map { channel ->
            val upper =
                mix(
                    channel(source.pixels[top * source.width + left]),
                    channel(
                        source.pixels[
                            top * source.width +
                                right,
                        ],
                    ),
                    alongX,
                )
            val lower =
                mix(
                    channel(source.pixels[bottom * source.width + left]),
                    channel(
                        source.pixels[
                            bottom * source.width +
                                right,
                        ],
                    ),
                    alongX,
                )
            (upper + (lower - upper) * alongY).roundToInt()
        }
    return opaque(red, green, blue)
}

private fun mix(
    from: Int,
    to: Int,
    part: Double,
): Double = from + (to - from) * part

/** Fills up with paper colour to [MIN_EDGE], for a line that is too flat to be scaled up. */
private fun padded(
    source: Raster,
    paper: Int,
): Raster {
    val width = maxOf(source.width, MIN_EDGE)
    val height = maxOf(source.height, MIN_EDGE)
    if (width == source.width && height == source.height) return source
    val output = IntArray(width * height) { paper }
    for (row in 0 until source.height) {
        source.pixels.copyInto(output, row * width, row * source.width, (row + 1) * source.width)
    }
    return Raster(output, width, height)
}
