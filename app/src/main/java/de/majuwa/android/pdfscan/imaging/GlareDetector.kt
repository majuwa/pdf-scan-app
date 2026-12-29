package de.majuwa.android.pdfscan.imaging

import de.majuwa.android.pdfscan.imaging.GlareThresholds as Limits

/** What the glare rules need to know about one tile. */
private class Light(
    val contrast: Double,
    val clippedShare: Double,
)

/** The paper brightness at every point of the page. */
private fun interface Reference {
    fun at(
        u: Double,
        v: Double,
    ): Double
}

/**
 * Finds the areas of a page where glare probably hides or fades content, in a small rendering of the
 * page without any correction. A tile is washed out when it is clearly brighter than the paper and
 * low in contrast, or mostly near clipping while the page around it is not.
 */
object GlareDetector {
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): GlareMask {
        val grid = TileGrid.of(pixels, width, height)
        val columns = grid.columns
        val rows = grid.rows
        val paper = referenceOf(grid)
        val empty = GlareMask(width, height, columns, rows, BooleanArray(grid.tiles.size))
        val light = List(grid.tiles.size) { measure(pixels, empty, it) }

        val found =
            BooleanArray(grid.tiles.size) {
                val tile = grid.tiles[it]
                val level = paper?.at(tile.u, tile.v)
                val brighter =
                    level != null &&
                        tile.luma - level >= Limits.BRIGHTER_THAN_PAPER &&
                        light[it].contrast <= Limits.MAX_CONTRAST
                val clipped =
                    light[it].clippedShare >= Limits.MIN_CLIPPED_SHARE &&
                        (level == null || level <= Limits.MAX_PAPER_FOR_CLIPPING)
                brighter || clipped
            }
        var kept = groups(found, columns, rows).filter { it.size >= Limits.MIN_AREA_TILES }
        // Without paper, only a clipped spot in unclipped surroundings can be told from a white page.
        if (paper == null) kept = kept.filter { standsOut(it, found, columns, rows, light) }

        val mask = BooleanArray(found.size)
        kept.forEach { group -> group.forEach { mask[it] = true } }
        return GlareMask(width, height, columns, rows, closed(mask, columns, rows))
    }

    private fun standsOut(
        group: List<Int>,
        found: BooleanArray,
        columns: Int,
        rows: Int,
        light: List<Light>,
    ): Boolean {
        val around = around(group, found, columns, rows, Limits.AROUND_RADIUS)
        if (around.isEmpty()) return false
        return around.map { light[it].clippedShare }.toDoubleArray().median() <= Limits.MAX_CLIPPED_AROUND
    }

    /**
     * A robust plane through the flat tiles, started at their median, or null on a page without
     * paper. It does not ask for their colour, so that a large spot cannot set it: the paper around
     * holds the median.
     */
    private fun referenceOf(grid: TileGrid): Reference? {
        val flat =
            grid.tiles.filter { it.luma >= PaperThresholds.MIN_LUMA && it.spread <= PaperThresholds.MAX_BRIGHT_SPREAD }
        if (flat.size < Limits.MIN_REFERENCE_SHARE * grid.tiles.size) return null
        val lumas = DoubleArray(flat.size) { flat[it].luma }
        val median = lumas.median()
        val plane = reweightedFit(flat, lumas, PLANE_TERMS, median)
        // Not extrapolated beyond what was seen.
        val darkest = lumas.min()
        val brightest = lumas.max()
        return Reference { u, v ->
            (plane?.let { evaluate(it, basis(u, v)) } ?: median).coerceIn(darkest, brightest)
        }
    }

    private fun measure(
        pixels: IntArray,
        grid: GlareMask,
        index: Int,
    ): Light {
        val lumas = tilePixels(grid, index).map { lumaOf(pixels[it]) }.toDoubleArray()
        lumas.sort()
        return Light(
            contrast = lumas.percentile(0.95) - lumas.percentile(0.05),
            clippedShare = lumas.count { it >= Limits.NEAR_CLIPPING }.toDouble() / lumas.size,
        )
    }

    /** Fills gaps of a tile or so: inside a spot, tiles with much ink can miss the rules. */
    private fun closed(
        mask: BooleanArray,
        columns: Int,
        rows: Int,
    ): BooleanArray {
        fun any(
            set: BooleanArray,
            index: Int,
            value: Boolean,
        ): Boolean {
            var found = false
            forEachAround(index, columns, rows, 1) { if (set[it] == value) found = true }
            return found
        }
        val grown = BooleanArray(mask.size) { any(mask, it, true) }
        return BooleanArray(mask.size) { mask[it] || !any(grown, it, false) }
    }
}

private fun lumaOf(pixel: Int): Double =
    luma(red(pixel).toDouble(), green(pixel).toDouble(), blue(pixel).toDouble()) / CHANNEL_MAX

/** The indices into the analysis image of the pixels of one tile. */
internal fun tilePixels(
    grid: GlareMask,
    index: Int,
): IntArray {
    val column = index % grid.columns
    val row = index / grid.columns
    val left = column * PaperThresholds.TILE_SIZE
    val top = row * PaperThresholds.TILE_SIZE
    val width = (if (column == grid.columns - 1) grid.width else left + PaperThresholds.TILE_SIZE) - left
    val height = (if (row == grid.rows - 1) grid.height else top + PaperThresholds.TILE_SIZE) - top
    return IntArray(width * height) { (top + it / width) * grid.width + left + it % width }
}
