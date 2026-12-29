package de.majuwa.android.pdfscan.fill

import de.majuwa.android.pdfscan.imaging.CHANNELS
import de.majuwa.android.pdfscan.imaging.CHANNEL_MAX
import de.majuwa.android.pdfscan.imaging.GlareMask
import de.majuwa.android.pdfscan.imaging.PLANE_TERMS
import de.majuwa.android.pdfscan.imaging.PaperThresholds
import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.imaging.Tile
import de.majuwa.android.pdfscan.imaging.basis
import de.majuwa.android.pdfscan.imaging.evaluate
import de.majuwa.android.pdfscan.imaging.forEachAround
import de.majuwa.android.pdfscan.imaging.groups
import de.majuwa.android.pdfscan.imaging.luma
import de.majuwa.android.pdfscan.imaging.reweightedFit
import de.majuwa.android.pdfscan.text.Box
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt
import de.majuwa.android.pdfscan.fill.FillThresholds as Limits

/** Distance of a tile that is further from the spot than the surroundings that are measured. */
private const val FAR = Int.MAX_VALUE

/**
 * Finds the glare spots of a rendered page that can be covered without losing anything: smooth,
 * washed out, on a background of one even gradient. In any doubt a spot is left as it is. Whether
 * text is near is checked afterwards, see [awayFromText].
 */
object BackgroundFill {
    /** [check] is called now and then and throws to stop. */
    fun candidates(
        source: PixelSource,
        mask: GlareMask,
        check: () -> Unit = {},
    ): List<FillPatch> {
        if (!mask.judged) return emptyList()
        return groups(mask.tiles, mask.columns, mask.rows).mapNotNull { group ->
            check()
            Spot.of(mask, group)?.patch(source, check)
        }
    }
}

/** A glare spot and the distance, in tiles, of every tile around it. */
private class Spot(
    private val mask: GlareMask,
    private val distances: IntArray,
    private val left: Int,
    private val top: Int,
    private val right: Int,
    private val bottom: Int,
) {
    /** Null when the spot is not plain enough, see [FillThresholds]. */
    fun patch(
        source: PixelSource,
        check: () -> Unit,
    ): FillPatch? {
        val blocks = Blocks.of(source, mask, distances, Box(edgeX(left), edgeY(top), edgeX(right), edgeY(bottom)))
        check()
        val plane = blocks?.let(::planeOf) ?: return null
        val ring = blocks.all.filter { it.distance > Limits.HOLE_TILES }
        val evenness = blocks.steps { it.distance > Limits.HOLE_TILES }
        val even =
            ring.all {
                plane.offset(
                    it,
                ) <= Limits.RING_TOLERANCE && plane.pixelOffset(it) <= Limits.RING_PIXEL_TOLERANCE
            } &&
                evenness.first <= Limits.MAX_RING_STEP && evenness.second <= Limits.MAX_RING_STEP
        if (!even || !plain(blocks, plane, evenness, ring.maxOf { it.range })) return null
        val spread = ring.map { it.deviation }.sorted()
        return FillPatch(
            covered = runs { it <= Limits.SOLID_TILES },
            featherX = PaperThresholds.TILE_SIZE / mask.width.toDouble(),
            featherY = PaperThresholds.TILE_SIZE / mask.height.toDouble(),
            coefficients = plane.coefficients,
            lower = DoubleArray(CHANNELS) { channel -> ring.minOf { it.mean[channel] } },
            upper = DoubleArray(CHANNELS) { channel -> ring.maxOf { it.mean[channel] } },
            grain = minOf(spread[spread.size / 2], Limits.MAX_GRAIN),
        )
    }

    /** Whether the spot holds nothing but smooth, added light. */
    private fun plain(
        blocks: Blocks,
        plane: Plane,
        around: Pair<Double, Double>,
        range: Double,
    ): Boolean {
        val hole = blocks.all.filter { it.distance <= Limits.HOLE_TILES }
        val spot = hole.filter { it.distance == 0 }
        val white = spot.count { it.luma >= Limits.WHITE_LUMA && it.luma - plane.luma(it) >= Limits.MIN_LIFT }
        if (spot.isEmpty() || white < Limits.MIN_WHITE_SHARE * spot.size) return false
        val added =
            hole.all {
                plane.darker(it) <= Limits.MAX_DARKER && plane.darkestPixel(it) <= Limits.MAX_DARKER_PIXEL &&
                    it.range <= range + Limits.EXTRA_RANGE
            }
        val (step, bend) = blocks.steps { it.distance <= Limits.HOLE_TILES }
        return added &&
            step <= minOf(Limits.MAX_RING_STEP, around.first + Limits.EXTRA_STEP) &&
            bend <= minOf(Limits.MAX_RING_STEP, around.second + Limits.EXTRA_STEP)
    }

    private fun planeOf(blocks: Blocks): Plane? {
        val ring = blocks.all.filter { it.distance > Limits.HOLE_TILES }
        if (ring.isEmpty()) return null
        val places = ring.map { Tile(it.u, it.v, it.mean, 0.0) }
        val coefficients =
            (0 until CHANNELS).map { channel ->
                val values = DoubleArray(ring.size) { ring[it].mean[channel] }
                reweightedFit(places, values, PLANE_TERMS) ?: return null
            }
        return Plane(coefficients)
    }

    /** The tiles whose distance passes [wanted], one rectangle for each unbroken run of a row. */
    private fun runs(wanted: (Int) -> Boolean): List<Box> =
        (top until bottom).flatMap { row ->
            fun set(column: Int) = column in left until right && wanted(distances[row * mask.columns + column])
            val starts = (left until right).filter { set(it) && !set(it - 1) }
            val ends = (left until right).filter { set(it) && !set(it + 1) }
            starts.zip(ends) { first, last -> Box(edgeX(first), edgeY(row), edgeX(last + 1), edgeY(row + 1)) }
        }

    private fun edgeX(column: Int) = mask.xEdge(column)

    private fun edgeY(row: Int) = mask.yEdge(row)

    companion object {
        /**
         * The spot of [group], or null when it is too large, too near the border of the page or too
         * near other glare to be measured all around.
         */
        fun of(
            mask: GlareMask,
            group: List<Int>,
        ): Spot? {
            val columns = mask.columns
            val left = group.minOf { it % columns } - Limits.RING_TILES
            val right = group.maxOf { it % columns } + 1 + Limits.RING_TILES
            val top = group.minOf { it / columns } - Limits.RING_TILES
            val bottom = group.maxOf { it / columns } + 1 + Limits.RING_TILES
            val inside = left >= 0 && top >= 0 && right <= columns && bottom <= mask.rows
            val box = (right - left - 2 * Limits.RING_TILES) * (bottom - top - 2 * Limits.RING_TILES)
            val small =
                group.size <= Limits.MAX_SPOT_SHARE * mask.tiles.size &&
                    box <= Limits.MAX_BOX_SHARE * mask.tiles.size
            if (!inside || !small) return null
            val distances = IntArray(mask.tiles.size) { FAR }
            for (radius in Limits.RING_TILES downTo 0) {
                group.forEach { tile ->
                    forEachAround(tile, columns, mask.rows, radius) { distances[it] = minOf(distances[it], radius) }
                }
            }
            val other = distances.indices.any { distances[it] in 1..Limits.RING_TILES && mask.tiles[it] }
            return if (other) null else Spot(mask, distances, left, top, right, bottom)
        }
    }
}

/** A few pixels of the page: their mean colour and how much they differ. Values from 0 to 1. */
private class Block(
    val u: Double,
    val v: Double,
    val distance: Int,
    val mean: DoubleArray,
    val lowest: DoubleArray,
    val highest: DoubleArray,
    val range: Double,
    val deviation: Double,
) {
    val luma = luma(mean[0], mean[1], mean[2])
}

private class Plane(
    val coefficients: List<DoubleArray>,
) {
    private fun at(
        block: Block,
        channel: Int,
    ) = evaluate(coefficients[channel], basis(block.u, block.v))

    fun luma(block: Block): Double = luma(at(block, 0), at(block, 1), at(block, 2))

    fun offset(block: Block): Double = (0 until CHANNELS).maxOf { abs(block.mean[it] - at(block, it)) }

    fun pixelOffset(block: Block): Double =
        (0 until CHANNELS).maxOf { maxOf(at(block, it) - block.lowest[it], block.highest[it] - at(block, it)) }

    fun darker(block: Block): Double = (0 until CHANNELS).maxOf { at(block, it) - block.mean[it] }

    fun darkestPixel(block: Block): Double = (0 until CHANNELS).maxOf { at(block, it) - block.lowest[it] }
}

/** The blocks of the neighbourhood of a spot, on a grid; those that are too far are null. */
private class Blocks(
    private val columns: Int,
    private val grid: Array<Block?>,
) {
    val all: List<Block> = grid.filterNotNull()

    /**
     * The largest difference between neighbouring blocks, and between two such differences in a
     * row, over all neighbours of which the middle one passes [wanted].
     */
    fun steps(wanted: (Block) -> Boolean): Pair<Double, Double> {
        var step = 0.0
        var bend = 0.0
        grid.indices.forEach { index ->
            val block = grid[index]?.takeIf(wanted) ?: return@forEach
            for ((dx, dy) in listOf(1 to 0, 0 to 1)) {
                val (across, curve) = change(block, neighbour(index, -dx, -dy), neighbour(index, dx, dy))
                step = maxOf(step, across)
                bend = maxOf(bend, curve)
            }
        }
        return step to bend
    }

    /** The largest difference to the blocks on both sides, and between these two differences. */
    private fun change(
        block: Block,
        before: Block?,
        after: Block?,
    ): Pair<Double, Double> {
        var step = 0.0
        var bend = 0.0
        for (channel in 0 until CHANNELS) {
            val down = before?.let { block.mean[channel] - it.mean[channel] }
            val up = after?.let { it.mean[channel] - block.mean[channel] }
            step = maxOf(step, abs(down ?: 0.0), abs(up ?: 0.0))
            if (down != null && up != null) bend = maxOf(bend, abs(up - down))
        }
        return step to bend
    }

    private fun neighbour(
        index: Int,
        dx: Int,
        dy: Int,
    ): Block? {
        val x = index % columns + dx
        val y = index / columns + dy
        return if (x in 0 until columns && y >= 0 && y < grid.size / columns) grid[y * columns + x] else null
    }

    companion object {
        /** The blocks of the rectangle [area] of the page, or null when it is too small for any. */
        fun of(
            source: PixelSource,
            mask: GlareMask,
            distances: IntArray,
            area: Box,
        ): Blocks? {
            val longest = maxOf(source.width, source.height)
            val size = maxOf(Limits.MIN_BLOCK, (longest + Limits.BLOCKS_ALONG_PAGE / 2) / Limits.BLOCKS_ALONG_PAGE)
            val left = floor(area.left * source.width).toInt()
            val top = floor(area.top * source.height).toInt()
            val width = ceil(area.right * source.width).toInt().coerceAtMost(source.width) - left
            val height = ceil(area.bottom * source.height).toInt().coerceAtMost(source.height) - top
            val columns = width / size
            val rows = height / size
            if (columns < 1 || rows < 1) return null
            val grid = arrayOfNulls<Block>(columns * rows)
            val band = IntArray(width * size)
            val pixels = IntArray(size * size)
            val tile = PaperThresholds.TILE_SIZE.toDouble()
            for (row in 0 until rows) {
                source.read(left, top + row * size, width, size, band)
                val v = (top + row * size + size / 2.0) / source.height
                val tileRow = (v * mask.height / tile).toInt().coerceAtMost(mask.rows - 1)
                for (column in 0 until columns) {
                    val u = (left + column * size + size / 2.0) / source.width
                    val tileColumn = (u * mask.width / tile).toInt().coerceAtMost(mask.columns - 1)
                    val distance = distances[tileRow * mask.columns + tileColumn]
                    if (distance == FAR) continue
                    for (y in 0 until size) {
                        band.copyInto(pixels, y * size, y * width + column * size, y * width + (column + 1) * size)
                    }
                    grid[row * columns + column] = block(u, v, distance, pixels)
                }
            }
            return Blocks(columns, grid)
        }

        private fun block(
            u: Double,
            v: Double,
            distance: Int,
            pixels: IntArray,
        ): Block {
            val sum = DoubleArray(CHANNELS)
            val lowest = DoubleArray(CHANNELS) { 1.0 }
            val highest = DoubleArray(CHANNELS)
            var darkest = 1.0
            var brightest = 0.0
            var squares = 0.0
            var lumas = 0.0
            for (pixel in pixels) {
                var light = 0.0
                for (channel in 0 until CHANNELS) {
                    val value = channelOf(pixel, channel) / CHANNEL_MAX.toDouble()
                    sum[channel] += value
                    lowest[channel] = minOf(lowest[channel], value)
                    highest[channel] = maxOf(highest[channel], value)
                    light += LUMA_WEIGHTS[channel] * value
                }
                darkest = minOf(darkest, light)
                brightest = maxOf(brightest, light)
                lumas += light
                squares += light * light
            }
            val mean = DoubleArray(CHANNELS) { sum[it] / pixels.size }
            val average = lumas / pixels.size
            val deviation = sqrt(maxOf(0.0, squares / pixels.size - average * average))
            return Block(u, v, distance, mean, lowest, highest, brightest - darkest, deviation)
        }
    }
}
