package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import de.majuwa.android.pdfscan.imaging.GlareThresholds as Limits

/** What the glare rules need to know about one tile, as luma from 0 to 1. */
private class Light(
    val floor: Double,
    val contrast: Double,
    val clippedShare: Double,
)

/** A level of brightness at every point of the page. */
private fun interface Reference {
    fun at(
        u: Double,
        v: Double,
    ): Double
}

/** [median] is the typical brightness of the paper. */
private class Paper(
    val level: Reference,
    val median: Double,
)

/**
 * Finds the areas of a page where glare probably hides or fades content, in a small rendering of the
 * page without any correction. A tile is washed out when it is clearly brighter than the paper and
 * low in contrast, mostly near clipping while the page around it is not, or, where it holds ink,
 * when both its ink and its paper are brighter than on the rest of the page.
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
        val empty = GlareMask(width, height, columns, rows, BooleanArray(grid.tiles.size))
        val light = List(grid.tiles.size) { measure(pixels, empty, it) }
        val paper = paperOf(grid)
        val ink = inkOf(grid, light)

        val found =
            BooleanArray(grid.tiles.size) {
                isGlare(grid.tiles[it], light[it], paper?.level, ink)
            }
        var kept = groups(found, columns, rows).filter { it.size >= Limits.MIN_AREA_TILES }
        // Without paper, only a clipped spot in unclipped surroundings can be told from a white page.
        if (paper == null) kept = kept.filter { standsOut(it, found, columns, rows, light) }

        val mask = BooleanArray(found.size)
        kept.forEach { group -> group.forEach { mask[it] = true } }
        val judged = paper == null || paper.median <= 1 - Limits.BRIGHTER_THAN_PAPER
        return GlareMask(width, height, columns, rows, closed(mask, columns, rows), judged)
    }

    private fun isGlare(
        tile: Tile,
        light: Light,
        paper: Reference?,
        ink: Reference?,
    ): Boolean {
        val level = paper?.at(tile.u, tile.v)
        val lift = if (level == null) 0.0 else tile.luma - level
        val washedOut = lift >= Limits.BRIGHTER_THAN_PAPER && light.contrast <= Limits.MAX_CONTRAST
        val veiled =
            ink != null &&
                light.contrast >= Limits.INK_CONTRAST &&
                lift >= Limits.RAISED_BRIGHT &&
                light.floor - ink.at(tile.u, tile.v) >= Limits.RAISED_FLOOR
        val clipped =
            light.clippedShare >= Limits.MIN_CLIPPED_SHARE &&
                (level == null || level <= Limits.MAX_PAPER_FOR_CLIPPING)
        return washedOut || veiled || clipped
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
     * The brightness of the largest surface in a colour that paper can have, or null on a page
     * without paper. A surface is a connected group of flat tiles without a step in brightness or
     * colour, so that a printed box is not the same surface as the paper around it.
     */
    private fun paperOf(grid: TileGrid): Paper? {
        val flat =
            BooleanArray(grid.tiles.size) {
                val tile = grid.tiles[it]
                tile.luma >= PaperThresholds.MIN_LUMA &&
                    tile.spread <= PaperThresholds.MAX_BRIGHT_SPREAD &&
                    isPaperTint(tile.colour)
            }
        val surface =
            groups(flat, grid.columns, grid.rows) { from, to -> sameSurface(grid.tiles[from], grid.tiles[to]) }
                .maxByOrNull { it.size }
                ?.takeIf { it.size >= Limits.MIN_REFERENCE_SHARE * grid.tiles.size }
                ?: return null
        val tiles = surface.map { grid.tiles[it] }
        val lumas = DoubleArray(tiles.size) { tiles[it].luma }
        return Paper(plane(tiles, lumas), lumas.median())
    }

    /** The dark floor of print on the page, or null when there is little of it. */
    private fun inkOf(
        grid: TileGrid,
        light: List<Light>,
    ): Reference? {
        val inked = grid.tiles.indices.filter { light[it].contrast >= Limits.INK_CONTRAST }
        if (inked.size < Limits.MIN_REFERENCE_SHARE * grid.tiles.size) return null
        val floors = DoubleArray(inked.size) { light[inked[it]].floor }
        return plane(inked.map { grid.tiles[it] }, floors)
    }

    /** A robust plane through [values] at the places of [tiles], started at their median. */
    private fun plane(
        tiles: List<Tile>,
        values: DoubleArray,
    ): Reference {
        val median = values.median()
        val coefficients = reweightedFit(tiles, values, PLANE_TERMS, median)
        // Not extrapolated beyond what was seen.
        val lowest = values.min()
        val highest = values.max()
        return Reference { u, v ->
            (coefficients?.let { evaluate(it, basis(u, v)) } ?: median).coerceIn(lowest, highest)
        }
    }

    private fun isPaperTint(colour: DoubleArray): Boolean {
        val (red, green, blue) = colour
        return abs(red / green - 1) <= Limits.MAX_PAPER_TINT && abs(blue / green - 1) <= Limits.MAX_PAPER_TINT
    }

    private fun sameSurface(
        one: Tile,
        other: Tile,
    ): Boolean {
        fun tint(
            tile: Tile,
            channel: Int,
        ) = tile.colour[channel] / tile.colour[1]
        return abs(one.luma - other.luma) <= Limits.SURFACE_LUMA_STEP &&
            abs(tint(one, 0) - tint(other, 0)) <= Limits.SURFACE_TINT_STEP &&
            abs(tint(one, 2) - tint(other, 2)) <= Limits.SURFACE_TINT_STEP
    }

    private fun measure(
        pixels: IntArray,
        grid: GlareMask,
        index: Int,
    ): Light {
        val lumas = tilePixels(grid, index).map { lumaOf(pixels[it]) }.toDoubleArray()
        lumas.sort()
        val floor = lumas.percentile(Limits.FLOOR_PERCENTILE)
        return Light(
            floor = floor,
            contrast = lumas.percentile(0.95) - floor,
            clippedShare = lumas.count { it >= Limits.NEAR_CLIPPING }.toDouble() / lumas.size,
        )
    }

    /** Fills gaps of a tile or so: inside a spot, some tiles can miss the rules. */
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

internal fun lumaOf(pixel: Int): Double =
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
