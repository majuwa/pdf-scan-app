package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.isUncertain

/** A page is never uploaded as a whole: at most this part of it. */
internal const val MAX_PAGE_PART = 0.6
internal const val MAX_REGIONS = 12

/** More lines than this make two areas, so that one of them can still fit the limit. */
private const val MAX_LINES = 12

/** How far above and below a line is kept, as a part of its height. */
private const val LINE_PADDING = 0.25

/**
 * The difficult areas of a page: the lines with uncertain words or under glare, merged within their
 * block, and areas under glare without any word. [areas] are the bounding boxes of the glare and
 * [covered] its parts. Areas over the limits come last and are marked as skipped.
 */
fun chooseRegions(
    text: PageText,
    areas: List<Box>,
    covered: List<Box>,
): List<RegionReading> {
    val lines = text.lines
    val difficult = lines.indices.filter { index -> lines[index].words.any { it.isUncertain(covered) } }
    val groups = groups(difficult, lines)
    val unclaimed = areas.toMutableList()
    val withText =
        groups.map { group ->
            val keep = group.map { lineArea(lines[it], lines) }
            // A glare area may hide more than the recognised words: what of it holds no other word is kept too.
            val touched = unclaimed.filter { area -> keep.any { it.overlaps(area) } }
            unclaimed.removeAll(touched)
            val parts = hidden(touched, covered, lines, group)
            Region(group, keep + parts, parts)
        }
    val words = lines.flatMap { it.words }
    val withoutText =
        unclaimed.mapNotNull { area ->
            // A bounding box can reach over words that are clear themselves; those stay out.
            val parts =
                if (words.none { it.box.overlaps(area) }) {
                    listOf(area)
                } else {
                    covered.filter { part -> part.overlaps(area) && words.none { it.box.overlaps(part) } }
                }
            parts.takeIf { it.isNotEmpty() }?.let { Region(emptyList(), it, it) }
        }
    return limited(withText + withoutText, covered)
}

/** Lines that follow each other in the same block, at most [MAX_LINES]. */
private fun groups(
    difficult: List<Int>,
    lines: List<TextLine>,
): List<List<Int>> {
    val groups = mutableListOf<MutableList<Int>>()
    for (index in difficult) {
        val last = groups.lastOrNull()
        val follows =
            last != null && last.size < MAX_LINES && last.last() == index - 1 &&
                lines[index - 1].block == lines[index].block
        if (follows) last.add(index) else groups.add(mutableListOf(index))
    }
    return groups
}

/** The line across the whole width of its block, where words may be that were not recognised. */
private fun lineArea(
    line: TextLine,
    lines: List<TextLine>,
): Box {
    val block =
        lines
            .filter { it.block == line.block }
            .flatMap { it.words }
            .map { it.box }
            .bounds()
    val own = line.words.map { it.box }.bounds()
    val padding = (own.bottom - own.top) * LINE_PADDING
    return Box(
        block.left,
        (own.top - padding).coerceAtLeast(0.0),
        block.right,
        (own.bottom + padding).coerceAtMost(1.0),
    )
}

private fun hidden(
    areas: List<Box>,
    covered: List<Box>,
    lines: List<TextLine>,
    group: List<Int>,
): List<Box> {
    val others = lines.indices.filterNot { it in group }.flatMap { lines[it].words }
    return covered.filter { part -> areas.any { it.overlaps(part) } && others.none { it.box.overlaps(part) } }
}

/** Areas under glare first, then the others in reading order, as long as the limits allow. */
private fun limited(
    regions: List<Region>,
    covered: List<Box>,
): List<RegionReading> {
    var part = 0.0
    var count = 0
    val ordered = regions.sortedBy { region -> if (covered.any { it.overlaps(region.box) }) 0 else 1 }
    return ordered.map { region ->
        val size = region.box.area
        val fits = count < MAX_REGIONS && part + size <= MAX_PAGE_PART
        if (fits) {
            count++
            part += size
        }
        RegionReading(region, skipped = !fits)
    }
}
