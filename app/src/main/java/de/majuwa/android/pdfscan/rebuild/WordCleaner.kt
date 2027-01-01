package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val PASSES = 2
private const val MAX_PAD = 2

/** The ink of one word on clean paper. */
internal class WordInk(
    /** The box whose outermost rows and columns hold no ink, with all the ink of the word inside. */
    val box: Rect,
    /** [box] with a little of the paper around it: what is painted white when the word is retyped. */
    val painted: Rect,
    /** The first and last rows and columns with ink. */
    val bounds: Rect,
    /** The boxes of the connected marks, specks of one pixel left out. */
    val marks: List<Rect>,
    /** The longest unbroken run of ink in a row. */
    val longestRun: Int,
    /** The colour of the print, as RGB. */
    val colour: Int,
)

/** How far the sides of a box may move outwards, in pixels. */
internal data class Room(
    val left: Int,
    val right: Int,
    val vertical: Int,
)

/** The pixels around a recognised box that its cleaned box can need. */
private class Window(
    source: PixelSource,
    val area: Rect,
) {
    private val pixels = IntArray(area.area).also { source.read(area.left, area.top, area.width, area.height, it) }

    fun at(
        x: Int,
        y: Int,
    ): Int = pixels[(y - area.top) * area.width + x - area.left]

    fun rowHasInk(
        y: Int,
        box: Rect,
    ): Boolean = (box.left until box.right).any { isInk(at(it, y)) }

    fun columnHasInk(
        x: Int,
        box: Rect,
    ): Boolean = (box.top until box.bottom).any { isInk(at(x, it)) }
}

/**
 * Grows [found], the box of the recognition, until no ink crosses its sides, and describes the ink
 * inside. Null when there is no clean paper around the word within [room], or when the box holds
 * faint print beside the word.
 */
internal fun cleanWord(
    source: PixelSource,
    found: Rect,
    room: Room,
): WordInk? {
    val area =
        Rect(
            maxOf(0, found.left - room.left),
            maxOf(0, found.top - room.vertical),
            minOf(source.width, found.right + room.right),
            minOf(source.height, found.bottom + room.vertical),
        )
    if (found.width <= 0 || found.height <= 0) return null
    val window = Window(source, area)
    var box = found
    repeat(PASSES) { box = grown(window, box) ?: return null }
    if (!clean(window, box)) return null
    return describe(window, box, padded(window, box))
}

/** Each side moved outwards to the first row or column without ink, or null when there is none. */
private fun grown(
    window: Window,
    box: Rect,
): Rect? {
    var result = box
    while (window.rowHasInk(result.top, result)) {
        if (result.top <= window.area.top) return null
        result = result.copy(top = result.top - 1)
    }
    while (window.rowHasInk(result.bottom - 1, result)) {
        if (result.bottom >= window.area.bottom) return null
        result = result.copy(bottom = result.bottom + 1)
    }
    while (window.columnHasInk(result.left, result)) {
        if (result.left <= window.area.left) return null
        result = result.copy(left = result.left - 1)
    }
    while (window.columnHasInk(result.right - 1, result)) {
        if (result.right >= window.area.right) return null
        result = result.copy(right = result.right + 1)
    }
    return result
}

/** Whether all four sides are blank paper. A later side can have opened an earlier one again. */
private fun clean(
    window: Window,
    box: Rect,
): Boolean {
    val columns = box.left until box.right
    val rows = box.top until box.bottom
    val sides =
        listOf(
            columns.map { window.at(it, box.top) },
            columns.map { window.at(it, box.bottom - 1) },
            rows.map { window.at(box.left, it) },
            rows.map { window.at(box.right - 1, it) },
        )
    val paper = rows.flatMap { y -> columns.map { x -> window.at(x, y) } }.filterNot(::isInk)
    val tinted =
        median(paper.map { luma(it).toDouble() }) < Limits.PAPER_LUMA ||
            median(paper.map { chroma(it).toDouble() }) > Limits.PAPER_CHROMA
    return !tinted &&
        sides.all { side ->
            side.none(::isInk) &&
                median(side.map { luma(it).toDouble() }) >= Limits.PAPER_SIDE_LUMA &&
                median(side.map { chroma(it).toDouble() }) <= Limits.PAPER_SIDE_CHROMA
        }
}

/** [box] with up to two more rows and columns of paper on each side, for the soft edge of the print. */
private fun padded(
    window: Window,
    box: Rect,
): Rect {
    var result = box
    repeat(MAX_PAD) {
        val area = window.area
        if (result.top > area.top && !window.rowHasInk(result.top - 1, result)) {
            result = result.copy(top = result.top - 1)
        }
        if (result.bottom < area.bottom && !window.rowHasInk(result.bottom, result)) {
            result = result.copy(bottom = result.bottom + 1)
        }
        if (result.left > area.left && !window.columnHasInk(result.left - 1, result)) {
            result = result.copy(left = result.left - 1)
        }
        if (result.right < area.right && !window.columnHasInk(result.right, result)) {
            result = result.copy(right = result.right + 1)
        }
    }
    return result
}

private fun describe(
    window: Window,
    box: Rect,
    painted: Rect,
): WordInk? {
    val ink = BooleanArray(box.area) { isInk(window.at(box.left + it % box.width, box.top + it / box.width)) }
    val pixels = ink.indices.filter { ink[it] }.map { window.at(box.left + it % box.width, box.top + it / box.width) }
    // Specks of one pixel are no marks, so their surroundings are not excused from faint print.
    val groups = marks(ink, box.width).filter { it.size > 1 }
    val solid = BooleanArray(box.area)
    groups.forEach { group -> group.forEach { solid[it] = true } }
    if (pixels.isEmpty() || faintPrint(window, painted) { x, y -> box.holds(x, y) && solid[box.index(x, y)] }) {
        return null
    }
    val marks =
        groups
            .map { mark ->
                Rect(
                    box.left + mark.minOf { it % box.width },
                    box.top + mark.minOf { it / box.width },
                    box.left + mark.maxOf { it % box.width } + 1,
                    box.top + mark.maxOf { it / box.width } + 1,
                )
            }
    if (marks.isEmpty()) return null
    val bounds =
        Rect(marks.minOf { it.left }, marks.minOf { it.top }, marks.maxOf { it.right }, marks.maxOf { it.bottom })
    return WordInk(box, painted, bounds, marks, longestRun(ink, box.width), colour(pixels))
}

/**
 * Whether print too light to be ink lies away from the ink, such as pencil or a pale stamp: it would
 * be painted away with the word. The soft edge around the ink does not count.
 */
private fun faintPrint(
    window: Window,
    box: Rect,
    print: (Int, Int) -> Boolean,
): Boolean {
    val reach = maxOf(MAX_PAD, box.height / 10)
    val near = BooleanArray(box.area)
    for (y in box.top until box.bottom) {
        for (x in box.left until box.right) {
            if (!print(x, y)) continue
            for (row in maxOf(box.top, y - reach)..minOf(box.bottom - 1, y + reach)) {
                val start = (row - box.top) * box.width - box.left
                near.fill(true, start + maxOf(box.left, x - reach), start + minOf(box.right - 1, x + reach) + 1)
            }
        }
    }
    val faint =
        near.indices.count {
            !near[it] && luma(window.at(box.left + it % box.width, box.top + it / box.width)) < Limits.FAINT_LUMA
        }
    return faint > maxOf(1, (box.area * Limits.MAX_FAINT_SHARE).toInt())
}

/** The connected groups of set pixels, diagonal neighbours included. */
private fun marks(
    ink: BooleanArray,
    width: Int,
): List<List<Int>> {
    val seen = BooleanArray(ink.size)
    val height = ink.size / width
    return ink.indices.mapNotNull { start ->
        if (!ink[start] || seen[start]) return@mapNotNull null
        seen[start] = true
        val mark = mutableListOf(start)
        var next = 0
        while (next < mark.size) {
            val x = mark[next] % width
            val y = mark[next++] / width
            for (row in maxOf(0, y - 1)..minOf(height - 1, y + 1)) {
                for (column in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                    val index = row * width + column
                    if (ink[index] && !seen[index]) {
                        seen[index] = true
                        mark += index
                    }
                }
            }
        }
        mark
    }
}

private fun longestRun(
    ink: BooleanArray,
    width: Int,
): Int {
    var longest = 0
    var run = 0
    ink.indices.forEach {
        if (it % width == 0) run = 0
        run = if (ink[it]) run + 1 else 0
        longest = maxOf(longest, run)
    }
    return longest
}

/** The median of the darkest part of the ink; black when that is dark and grey. */
private fun colour(pixels: List<Int>): Int {
    val darkest = pixels.sortedBy(::luma).take(maxOf(1, (pixels.size * Limits.COLOUR_SHARE).toInt()))

    fun channel(shift: Int) = darkest.map { it shr shift and 0xFF }.sorted()[darkest.size / 2]
    val colour = (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    val black = luma(colour) < Limits.BLACK_LUMA && chroma(colour) < Limits.BLACK_CHROMA
    return if (black) 0 else colour
}
