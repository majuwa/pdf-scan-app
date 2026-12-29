package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.imaging.forEachAround
import de.majuwa.android.pdfscan.imaging.groups
import kotlin.math.ceil
import kotlin.math.roundToInt
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val MM_PER_INCH = 25.4
private const val MM_PER_CM = 10.0
private const val MIN_TILE = 4

/** Squares of about 2 mm over the page, the last row and column smaller. */
internal class Grid(
    val width: Int,
    val height: Int,
    dpi: Double,
) {
    val tile: Int = maxOf(MIN_TILE, (Limits.TILE_MM / MM_PER_INCH * dpi).roundToInt())
    val columns: Int = (width + tile - 1) / tile
    val rows: Int = (height + tile - 1) / tile
    val size: Int = columns * rows

    /** How many tiles cover [PICTURE_CM2][Limits.PICTURE_CM2]. */
    val pictureTiles: Int = ceil(Limits.PICTURE_CM2 / square(tile / dpi * MM_PER_INCH / MM_PER_CM)).toInt()

    /** The tiles that [rect] touches. */
    fun tiles(rect: Rect): List<Int> =
        (rect.top / tile..(rect.bottom - 1) / tile).flatMap { row ->
            (rect.left / tile..(rect.right - 1) / tile).map { row * columns + it }
        }

    private fun square(value: Double) = value * value
}

/** What the pixels of one tile are like, those of retyped words not counted. */
private class Tile {
    var count = 0
    var ink = 0
    private var hard = false
    private var faint = 0
    private var luma = 0L
    private var chroma = 0L

    fun add(argb: Int) {
        val light = luma(argb)
        val spread = chroma(argb)
        count++
        if (isInk(argb)) ink++
        if (light < Limits.BLANK_MIN_LUMA || spread > Limits.BLANK_MAX_CHROMA) hard = true
        if (light < Limits.BLANK_FAINT_LUMA || spread > Limits.BLANK_FAINT_CHROMA) faint++
        luma += light
        chroma += spread
    }

    val blank: Boolean
        get() =
            count == 0 ||
                (
                    !hard && faint <= count * Limits.MAX_FAINT_TILE_SHARE &&
                        luma >= Limits.BLANK_MEAN_LUMA * count && chroma <= Limits.BLANK_MEAN_CHROMA * count
                )
}

/** What stays of the picture. */
internal class Kept(
    val tiles: BooleanArray,
    /** The rectangles of the pictures. */
    val pictures: List<Rect>,
    /** The part of the page in pictures. */
    val pictureShare: Double,
)

/**
 * Which tiles of the page are not blank paper. [retyped] are the rectangles of the words that are
 * set as text; [glared] the tiles under glare, which are never blank. The tiles of [shown], words
 * that the picture has to show, stay too, however pale they are; they do not make pictures.
 */
internal fun keptTiles(
    source: PixelSource,
    grid: Grid,
    retyped: List<Rect>,
    glared: Set<Int>,
    check: () -> Unit,
    shown: List<Rect> = emptyList(),
): Kept {
    val tiles = measure(source, grid, retyped, check)
    val marked = BooleanArray(grid.size) { it in glared || !tiles[it].blank }
    val kept = BooleanArray(grid.size)
    val needed = marked.indices.filter { marked[it] } + shown.flatMap(grid::tiles)
    needed.forEach { index ->
        forEachAround(index, grid.columns, grid.rows, 1) { kept[it] = true }
    }
    keepEnclosed(kept, grid)

    val inPicture = BooleanArray(grid.size)
    val pictures =
        groups(marked, grid.columns, grid.rows)
            .filter { group -> isPicture(group.map { tiles[it] }, grid) }
            .map { group -> bounds(group, grid) }
    pictures.forEach { picture -> grid.tiles(picture).forEach { inPicture[it] = true } }
    inPicture.indices.filter { inPicture[it] }.forEach { kept[it] = true }
    return Kept(kept, pictures, inPicture.count { it }.toDouble() / grid.size)
}

private fun measure(
    source: PixelSource,
    grid: Grid,
    retyped: List<Rect>,
    check: () -> Unit,
): Array<Tile> {
    val tiles = Array(grid.size) { Tile() }
    val band = IntArray(grid.width * grid.tile)
    for (row in 0 until grid.rows) {
        check()
        val top = row * grid.tile
        val height = minOf(grid.tile, grid.height - top)
        source.read(0, top, grid.width, height, band)
        val excluded = BooleanArray(grid.width * height)
        retyped.filter { it.top < top + height && it.bottom > top }.forEach { rect ->
            for (y in maxOf(rect.top, top) until minOf(rect.bottom, top + height)) {
                excluded.fill(true, (y - top) * grid.width + rect.left, (y - top) * grid.width + rect.right)
            }
        }
        for (index in excluded.indices) {
            if (!excluded[index]) tiles[row * grid.columns + index % grid.width / grid.tile].add(band[index])
        }
    }
    return tiles
}

/** Blank areas that do not reach the border of the page are light parts of pictures. */
private fun keepEnclosed(
    kept: BooleanArray,
    grid: Grid,
) {
    val blank = BooleanArray(grid.size) { !kept[it] }
    groups(blank, grid.columns, grid.rows)
        .filterNot { group ->
            group.any {
                val column = it % grid.columns
                val row = it / grid.columns
                column == 0 || row == 0 || column == grid.columns - 1 || row == grid.rows - 1
            }
        }.forEach { group -> group.forEach { kept[it] = true } }
}

private fun isPicture(
    tiles: List<Tile>,
    grid: Grid,
): Boolean =
    tiles.size >= grid.pictureTiles &&
        tiles.sumOf { it.ink } >= tiles.sumOf { it.count } * Limits.PICTURE_INK_SHARE

/** The rectangle around a group of tiles, one tile wider. */
private fun bounds(
    group: List<Int>,
    grid: Grid,
): Rect =
    Rect(
        maxOf(0, (group.minOf { it % grid.columns } - 1) * grid.tile),
        maxOf(0, (group.minOf { it / grid.columns } - 1) * grid.tile),
        minOf(grid.width, (group.maxOf { it % grid.columns } + 2) * grid.tile),
        minOf(grid.height, (group.maxOf { it / grid.columns } + 2) * grid.tile),
    )
