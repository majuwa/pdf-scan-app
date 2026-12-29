package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.sqrt
import de.majuwa.android.pdfscan.imaging.MergeThresholds as Limits

/** How the blocks of one level are laid out and searched; [sample] is the step between pixels read. */
internal class Blocks(
    val size: Int,
    val step: Int,
    val search: Int,
    val sample: Int = 1,
)

/**
 * What was found for the block of the reference with the top left corner [x], [y]. [dx] and [dy]
 * lead to the best place, [correlation] is that there and [expected] that without any shift.
 * [unique] when no place further away is nearly as good.
 */
internal class BlockMatch(
    val x: Int,
    val y: Int,
    val dx: Double,
    val dy: Double,
    val correlation: Double,
    val expected: Double,
    val unique: Boolean,
) {
    val matched: Boolean
        get() = unique && correlation >= Limits.MIN_CORRELATION

    val verified: Boolean
        get() =
            expected >= Limits.VERIFIED_CORRELATION &&
                abs(dx) <= Limits.VERIFIED_DISTANCE &&
                abs(dy) <= Limits.VERIFIED_DISTANCE
}

/** The values of one block of the reference. */
private class Template(
    val values: IntArray,
    val offsets: IntArray,
) {
    val sum = values.sum().toLong()
    val spread = values.sumOf { it.toLong() * it } * values.size - sum * sum

    val textured: Boolean
        get() {
            val least = Limits.MIN_TEXTURE * CHANNEL_MAX * values.size
            return spread >= least * least
        }

    /** The zero-mean normalised cross-correlation with [picture] at [origin]; ignores light. */
    fun correlate(
        picture: ByteArray,
        origin: Int,
    ): Double {
        var products = 0
        var total = 0
        var squares = 0
        for (i in values.indices) {
            val value = picture[origin + offsets[i]].toInt() and CHANNEL_MAX
            products += values[i] * value
            total += value
            squares += value * value
        }
        val count = values.size.toLong()
        val other = squares * count - total.toLong() * total
        if (other <= 0) return 0.0
        return (products * count - sum * total) / sqrt(spread.toDouble() * other)
    }
}

/**
 * Looks for the textured blocks of [reference] in [picture], which shows the same page with a margin
 * of `blocks.search` pixels on every side. Blocks for which [skip] says so are left out.
 */
internal fun matchBlocks(
    reference: LumaPicture,
    picture: LumaPicture,
    blocks: Blocks,
    check: () -> Unit,
    skip: (x: Int, y: Int) -> Boolean = { _, _ -> false },
): List<BlockMatch> {
    val margin = blocks.search
    require(picture.width == reference.width + 2 * margin) { "The picture has no margin" }
    require(picture.height == reference.height + 2 * margin) { "The picture has no margin" }
    val found = mutableListOf<BlockMatch>()
    var y = 0
    while (y + blocks.size <= reference.height) {
        check()
        var x = 0
        while (x + blocks.size <= reference.width) {
            if (!skip(x, y)) match(reference, picture, blocks, x, y)?.let(found::add)
            x += blocks.step
        }
        y += blocks.step
    }
    return found
}

private fun template(
    reference: LumaPicture,
    blocks: Blocks,
    x: Int,
    y: Int,
    stride: Int,
): Template {
    val count = (blocks.size + blocks.sample - 1) / blocks.sample
    val values = IntArray(count * count)
    val offsets = IntArray(count * count)
    for (row in 0 until count) {
        for (column in 0 until count) {
            val i = row * count + column
            values[i] = reference[x + column * blocks.sample, y + row * blocks.sample]
            offsets[i] = row * blocks.sample * stride + column * blocks.sample
        }
    }
    return Template(values, offsets)
}

/**
 * Matches one block of [reference] in [picture], whose pixel at [margin] lies where the first one of
 * [reference] does. Null for a block without texture, which tells nothing.
 */
internal fun match(
    reference: LumaPicture,
    picture: LumaPicture,
    blocks: Blocks,
    x: Int,
    y: Int,
    margin: Int = blocks.search,
): BlockMatch? {
    val template = template(reference, blocks, x, y, picture.width)
    if (!template.textured) return null
    val search = blocks.search
    val side = 2 * search + 1
    val scores =
        DoubleArray(side * side) {
            val row = y + margin - search + it / side
            template.correlate(picture.values, row * picture.width + x + margin - search + it % side)
        }
    var best = search * side + search
    for (i in scores.indices) if (scores[i] > scores[best]) best = i
    val column = best % side
    val row = best / side
    val second =
        scores.indices
            .filter {
                abs(it % side - column) > Limits.LEAD_DISTANCE || abs(it / side - row) > Limits.LEAD_DISTANCE
            }.maxOfOrNull { scores[it] }
    return BlockMatch(
        x = x,
        y = y,
        dx = column - search + if (column in 1 until side - 1) peak(scores, best, 1) else 0.0,
        dy = row - search + if (row in 1 until side - 1) peak(scores, best, side) else 0.0,
        correlation = scores[best],
        expected = scores[search * side + search],
        unique = second == null || scores[best] - second >= Limits.MIN_LEAD,
    )
}

/** Where the top of the parabola through [best] and its neighbours at [stride] lies. */
private fun peak(
    scores: DoubleArray,
    best: Int,
    stride: Int,
): Double {
    val before = scores[best - stride]
    val after = scores[best + stride]
    val curvature = before - 2 * scores[best] + after
    return if (curvature >= 0) 0.0 else ((before - after) / (2 * curvature)).coerceIn(-0.5, 0.5)
}
