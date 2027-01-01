package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import de.majuwa.android.pdfscan.imaging.MergeThresholds as Limits

/**
 * One shot on the tile grid of the glare mask: its analysis picture, rendered through its map, its
 * glare, and which tiles lie inside its photo.
 */
class ShotView(
    val pixels: IntArray,
    val glare: GlareMask,
    val inside: BooleanArray,
) {
    val glareShare: Double
        get() = glare.tiles.count { it }.toDouble() / glare.tiles.size

    companion object {
        /** Which tiles of the grid of [glare] lie wholly inside the photo that [map] points into. */
        fun inside(
            map: PageMap,
            glare: GlareMask,
        ): BooleanArray {
            val out = DoubleArray(2)

            fun holds(
                u: Double,
                v: Double,
            ): Boolean {
                map.map(u, v, out)
                return out[0] in 0.0..1.0 && out[1] in 0.0..1.0
            }
            return BooleanArray(glare.columns * glare.rows) {
                val column = it % glare.columns
                val row = it / glare.columns
                val left = glare.xEdge(column)
                val right = glare.xEdge(column + 1)
                val top = glare.yEdge(row)
                val bottom = glare.yEdge(row + 1)
                holds(left, top) && holds(right, top) && holds(right, bottom) && holds(left, bottom)
            }
        }
    }
}

/** A further shot; [view] is null when it was not matched. */
class Donor(
    val level: MatchLevel,
    val view: ShotView?,
    val blocks: List<CheckedBlock> = emptyList(),
)

/**
 * What the merge did. [levels] belong to the further shots, [replacedAreas] counts the glare areas
 * that got pixels of another shot. [alone] is the index of the shot used for the whole page when
 * nothing was combined (0 is the first one). [glare] when the first shot has glare.
 */
data class MergeSummary(
    val levels: List<MatchLevel>,
    val replacedAreas: Int,
    val alone: Int = 0,
    val glare: Boolean = false,
)

/** Which pixels of which shot the page takes. [blend] is null when nothing is replaced. */
class MergePlan(
    val summary: MergeSummary,
    val blend: ShotBlend?,
)

/** The gains of one shot at the tile corners, three per corner. */
private class Gains(
    size: Int,
) {
    val sums = DoubleArray(size * CHANNELS)
    val counts = IntArray(size)
}

/** Decides tile by tile which shot a page takes (design 10 of multi-shot-merge). */
class MergePlanner(
    private val first: ShotView,
    private val donors: List<Donor>,
) {
    private val mask = first.glare
    private val columns = mask.columns
    private val rows = mask.rows
    private val labels = IntArray(columns * rows)
    private val print by lazy { picture(first.pixels) }
    private val gains = donors.indices.associateWith { Gains((columns + 1) * (rows + 1)) }

    fun plan(): MergePlan {
        val grown = BooleanArray(labels.size) { near(mask.tiles, it) }
        var replaced = 0
        for (area in groups(grown, columns, rows)) {
            if (replace(area, grown)) replaced++
        }
        val levels = donors.map { it.level }
        val glare = mask.tiles.any { it }
        return if (replaced > 0) {
            MergePlan(MergeSummary(levels, replaced, glare = glare), blend())
        } else {
            MergePlan(MergeSummary(levels, 0, alone(), glare), null)
        }
    }

    private fun near(
        set: BooleanArray,
        index: Int,
    ): Boolean {
        var found = false
        forEachAround(index, columns, rows, 1) { if (set[it]) found = true }
        return found
    }

    /** Whether tile [index] of the shot can be used: inside its photo and free of its glare. */
    private fun clean(
        donor: Donor,
        index: Int,
    ): Boolean {
        val view = donor.view ?: return false
        if (donor.level != MatchLevel.EXACT || near(view.glare.tiles, index)) return false
        var inside = true
        forEachAround(index, columns, rows, 1) { inside = inside && view.inside[it] }
        return inside
    }

    private fun replace(
        area: List<Int>,
        excluded: BooleanArray,
    ): Boolean {
        val clean = donors.map { donor -> area.filter { clean(donor, it) } }
        val order = donors.indices.sortedByDescending { clean[it].size }
        val claimed = mutableSetOf<Int>()
        val taken = mutableListOf<Pair<Int, List<Int>>>()
        for (index in order) {
            val tiles = clean[index].filterNot { it in claimed }
            claimed += tiles
            // The shot with more clean tiles came first; one that does not fit it is left out.
            if (tiles.isNotEmpty() && fitsOthers(index, tiles, taken) && take(index, tiles, area, excluded)) {
                taken += index to tiles
            }
        }
        return taken.isNotEmpty()
    }

    /**
     * Whether the shot [index] shows the same print as every shot that was already given tiles, where
     * [tiles] touch theirs. Under the glare they are not compared with the first shot.
     */
    private fun fitsOthers(
        index: Int,
        tiles: List<Int>,
        taken: List<Pair<Int, List<Int>>>,
    ): Boolean =
        taken.all { (other, others) ->
            val own = tiles.toSet()
            val theirs = others.toSet()
            val mine = tiles.filter { tile -> touches(theirs, tile) }
            val seam = mine + others.filter { tile -> touches(own, tile) }
            val one = donors[index].view
            val two = donors[other].view
            seam.isEmpty() || (one != null && two != null && fits(picture(one.pixels), picture(two.pixels), seam))
        }

    private fun touches(
        set: Set<Int>,
        index: Int,
    ): Boolean {
        var found = false
        forEachAround(index, columns, rows, 1) { if (it in set) found = true }
        return found
    }

    /** Gives [tiles] to the shot [index] when all checks pass. */
    private fun take(
        index: Int,
        tiles: List<Int>,
        area: List<Int>,
        excluded: BooleanArray,
    ): Boolean {
        val donor = donors[index]
        val view = donor.view ?: return false
        if (!alignedNear(donor, tiles) || !seamFits(view, tiles)) return false
        val light = light(view, area, excluded) ?: return false
        val under = tiles.filter { mask.tiles[it] }
        if (!helps(view, under, light)) return false
        tiles.forEach { tile ->
            labels[tile] = index + 1
            store(gains.getValue(index), tile, light)
        }
        return true
    }

    private fun alignedNear(
        donor: Donor,
        tiles: List<Int>,
    ): Boolean {
        val nearby =
            donor.blocks.filter { block ->
                val column = (0 until columns).last { mask.xEdge(it) <= block.u }
                val row = (0 until rows).last { mask.yEdge(it) <= block.v }
                tiles.any {
                    abs(it % columns - column) <= Limits.NEARBY_TILES && abs(it / columns - row) <= Limits.NEARBY_TILES
                }
            }
        val verified = nearby.count { it.verified }
        return verified >= Limits.NEARBY_VERIFIED &&
            nearby.size - verified <= Limits.NEARBY_UNVERIFIED_SHARE * nearby.size
    }

    /**
     * Whether both shots show the same print in the same place on the tiles around the glare, where
     * they are mixed. This is where print would be seen twice.
     */
    private fun seamFits(
        view: ShotView,
        tiles: List<Int>,
    ): Boolean = fits(print, picture(view.pixels), tiles.filterNot { mask.tiles[it] })

    private fun fits(
        one: LumaPicture,
        other: LumaPicture,
        tiles: List<Int>,
    ): Boolean {
        val window = Blocks(Limits.SEAM_WINDOW, Limits.SEAM_WINDOW, Limits.SEAM_SEARCH)
        val found =
            tiles.mapNotNull { tile ->
                val x = windowStart(tile % columns, mask::xEdge, one.width)
                val y = windowStart(tile / columns, mask::yEdge, one.height)
                match(one, other, window, x, y, margin = 0)
            }
        val failed =
            found.count {
                it.correlation < Limits.SEAM_CORRELATION ||
                    abs(it.dx) > Limits.SEAM_SHIFT ||
                    abs(it.dy) > Limits.SEAM_SHIFT
            }
        return failed <= Limits.SEAM_FAILED_SHARE * found.size
    }

    /** The start of the window around a tile, with room for the search on both sides. */
    private fun windowStart(
        index: Int,
        edge: (Int) -> Double,
        length: Int,
    ): Int {
        val middle = ((edge(index) + edge(index + 1)) / 2 * length).toInt()
        val last = length - Limits.SEAM_WINDOW - Limits.SEAM_SEARCH
        return (middle - Limits.SEAM_WINDOW / 2).coerceIn(Limits.SEAM_SEARCH, last)
    }

    private fun picture(pixels: IntArray): LumaPicture {
        val values = ByteArray(mask.width * mask.height)
        LumaPicture.convert(pixels, values.size, values, 0)
        return LumaPicture(values, mask.width, mask.height)
    }

    /**
     * The gain per channel that brings the shot to the light of the first one around [area], or null
     * when it cannot be told or the light differs too much from place to place.
     */
    private fun light(
        view: ShotView,
        area: List<Int>,
        excluded: BooleanArray,
    ): List<(Double, Double) -> Double>? {
        val closer = around(area, excluded, columns, rows, Limits.LIGHT_RING_FROM - 1).toSet()
        val ring =
            around(area, excluded, columns, rows, Limits.LIGHT_RING_TO)
                .filter { it !in closer && !mask.tiles[it] && !view.glare.tiles[it] && view.inside[it] }
        if (ring.size < Limits.LIGHT_TILES) return null
        val places =
            ring.map {
                val u = (mask.xEdge(it % columns) + mask.xEdge(it % columns + 1)) / 2
                val v = (mask.yEdge(it / columns) + mask.yEdge(it / columns + 1)) / 2
                Tile(u, v, DoubleArray(CHANNELS), 0.0)
            }
        val own = ring.map { brightness(first.pixels, it) }
        val other = ring.map { brightness(view.pixels, it) }
        return List(CHANNELS) { channel ->
            val ratios = DoubleArray(ring.size) { own[it][channel] / maxOf(other[it][channel], 1.0) }
            gain(places, ratios) ?: return null
        }
    }

    private fun gain(
        places: List<Tile>,
        ratios: DoubleArray,
    ): ((Double, Double) -> Double)? {
        val sorted = ratios.sortedArray()
        val median = ratios.median()
        val spread = sorted.percentile(Limits.LIGHT_PERCENTILE) / sorted.percentile(1 - Limits.LIGHT_PERCENTILE)
        if (median !in Limits.MIN_GAIN..Limits.MAX_GAIN || !(spread <= Limits.MAX_GAIN_SPREAD)) return null
        val plane = reweightedFit(places, ratios, PLANE_TERMS, median)
        return { u, v ->
            (plane?.let { evaluate(it, basis(u, v)) } ?: median).coerceIn(sorted.first(), sorted.last())
        }
    }

    private fun brightness(
        pixels: IntArray,
        tile: Int,
    ): DoubleArray {
        val indices = tilePixels(mask, tile)
        return listOf(::red, ::green, ::blue)
            .map { channel ->
                val values = DoubleArray(indices.size) { channel(pixels[indices[it]]).toDouble() }
                values.sort()
                values.percentile(Limits.LIGHT_PERCENTILE)
            }.toDoubleArray()
    }

    /** Glare only adds light, so under it the adjusted shot must be darker than the first one. */
    private fun helps(
        view: ShotView,
        tiles: List<Int>,
        light: List<(Double, Double) -> Double>,
    ): Boolean {
        var difference = 0.0
        var count = 0
        for (tile in tiles) {
            val u = (mask.xEdge(tile % columns) + mask.xEdge(tile % columns + 1)) / 2
            val v = (mask.yEdge(tile / columns) + mask.yEdge(tile / columns + 1)) / 2
            val factor = DoubleArray(CHANNELS) { light[it](u, v) }
            for (i in tilePixels(mask, tile)) {
                val pixel = view.pixels[i]
                val adjusted =
                    luma(
                        minOf(red(pixel) * factor[0], CHANNEL_MAX.toDouble()),
                        minOf(green(pixel) * factor[1], CHANNEL_MAX.toDouble()),
                        minOf(blue(pixel) * factor[2], CHANNEL_MAX.toDouble()),
                    )
                difference += lumaOf(first.pixels[i]) - adjusted / CHANNEL_MAX
                count++
            }
        }
        return count > 0 && difference / count >= Limits.MIN_BENEFIT
    }

    /** Adds the gains at the corners of [tile] and of its neighbours, where the seam reaches. */
    private fun store(
        gains: Gains,
        tile: Int,
        light: List<(Double, Double) -> Double>,
    ) {
        val column = tile % columns
        val row = tile / columns
        for (y in maxOf(0, row - 1)..minOf(rows, row + 2)) {
            for (x in maxOf(0, column - 1)..minOf(columns, column + 2)) {
                val corner = y * (columns + 1) + x
                gains.counts[corner]++
                for (c in 0 until CHANNELS) {
                    gains.sums[corner * CHANNELS + c] += light[c](mask.xEdge(x), mask.yEdge(y))
                }
            }
        }
    }

    private fun blend(): ShotBlend =
        ShotBlend(
            mask,
            labels,
            donors.indices.map { index ->
                val gains = gains.getValue(index)
                DoubleArray(gains.sums.size) {
                    val count = gains.counts[it / CHANNELS]
                    if (count == 0) 1.0 else gains.sums[it] / count
                }
            },
        )

    /** The shot to use for the whole page when nothing can be combined. */
    private fun alone(): Int {
        val share = first.glareShare
        if (!mask.judged || share < Limits.ALONE_MIN_GLARE) return 0
        val better =
            donors.indices.filter { index ->
                val view = donors[index].view
                donors[index].level != MatchLevel.NOT_MATCHED &&
                    view != null &&
                    view.glare.judged &&
                    view.inside.all { it } &&
                    view.glareShare <= share * Limits.ALONE_GLARE_RATIO
            }
        return better.minByOrNull { donors[it].view?.glareShare ?: 1.0 }?.let { it + 1 } ?: 0
    }
}
