package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box

/** A gap narrower than this part of a letter per letter of its words is no room for them. */
private const val MIN_LETTER = 0.25

/**
 * Gives every entry its line and box: that of its recognised word, else a share of the space
 * between the neighbours on the line. Without any recognised word the lines of the answer share
 * [area].
 */
internal fun place(
    entries: List<Entry>,
    area: Box,
) {
    val known = entries.filter { it.ocr != null }
    if (known.isEmpty()) {
        spreadLines(entries, area)
        return
    }
    known.forEach {
        val ocr = checkNotNull(it.ocr)
        it.box = ocr.word.box
        it.line = ocr.line
    }
    var index = 0
    while (index < entries.size) {
        if (entries[index].ocr != null) {
            index++
            continue
        }
        var end = index
        while (end < entries.size && entries[end].ocr == null) end++
        placeRun(entries.subList(index, end), entries.getOrNull(index - 1), entries.getOrNull(end), area)
        index = end
    }
}

/** Places words without boxes that stand between [before] and [after]. */
private fun placeRun(
    run: List<Entry>,
    before: Entry?,
    after: Entry?,
    area: Box,
) {
    // A line break in the answer decides between the line before and the line after.
    val next =
        run.partition { entry ->
            before == null || (after != null && after.line != before.line && entry.answerLine == after.answerLine)
        }
    fill(next.second, before, after?.takeIf { it.line == before?.line }, area)
    fill(next.first, before?.takeIf { it.line == after?.line }, after, area)
}

private fun fill(
    words: List<Entry>,
    before: Entry?,
    after: Entry?,
    area: Box,
) {
    val neighbour = before ?: after ?: return
    if (words.isEmpty()) return
    words.forEach { it.line = neighbour.line }
    val height = neighbour.box.bottom - neighbour.box.top
    var left = before?.box?.right ?: area.left
    var right = after?.box?.left ?: area.right
    var shared = words
    val needed = words.sumOf { length(it) } * height * MIN_LETTER * MIN_LETTER
    if (right - left <= needed) {
        // No room between the neighbours: share the space of one of them with it.
        left = before?.box?.left ?: left
        right = if (before != null) maxOf(after?.box?.left ?: right, before.box.right) else neighbour.box.right
        shared = if (before != null) listOf(before) + words else words + neighbour
    }
    spread(shared, Box(left, neighbour.box.top, maxOf(right, left), neighbour.box.bottom))
}

private fun length(entry: Entry): Int = (entry.representative?.length ?: 1) + 1

/** Shares the width of [space] by the length of the words. */
private fun spread(
    words: List<Entry>,
    space: Box,
) {
    val total = words.sumOf { length(it) }
    var left = space.left
    for (word in words) {
        val width = (space.right - space.left) * length(word) / total
        word.box = Box(left, space.top, left + width, space.bottom)
        left += width
    }
}

private fun spreadLines(
    entries: List<Entry>,
    area: Box,
) {
    val lines = entries.groupBy { it.answerLine }.entries.sortedBy { it.key }
    val height = (area.bottom - area.top) / lines.size.coerceAtLeast(1)
    lines.forEachIndexed { index, line ->
        val top = area.top + index * height
        line.value.forEach { it.line = index }
        spread(line.value, Box(area.left, top, area.right, top + height))
    }
}
