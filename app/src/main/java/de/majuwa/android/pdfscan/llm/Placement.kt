package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box

/** A gap narrower than this part of a letter per letter of its words is no room for them. */
private const val MIN_LETTER = 0.25

internal fun middle(box: Box): Double = (box.top + box.bottom) / 2

/**
 * Gives every entry its line and box: that of its recognised word, else a share of the space
 * between the neighbours on the line, or for a line without any recognised word of the hidden parts
 * there. Without any recognised word the lines of the answer share the area.
 */
internal fun place(
    entries: List<Entry>,
    region: Region,
) {
    val known = entries.filter { it.ocr != null }
    if (known.isEmpty()) {
        spreadLines(entries, region.box)
        return
    }
    known.forEach {
        val ocr = checkNotNull(it.ocr)
        it.box = ocr.word.box
        it.line = ocr.line.toDouble()
    }
    var index = 0
    while (index < entries.size) {
        if (entries[index].ocr != null) {
            index++
            continue
        }
        var end = index
        while (end < entries.size && entries[end].ocr == null) end++
        placeRun(entries.subList(index, end), entries.getOrNull(index - 1), entries.getOrNull(end), region)
        index = end
    }
}

/** Places words without boxes that stand between [before] and [after]. */
private fun placeRun(
    run: List<Entry>,
    before: Entry?,
    after: Entry?,
    region: Region,
) {
    // The line breaks of the answer say what belongs to a neighbour's line.
    val (behind, rest) = run.partition { before != null && it.answerLine == before.answerLine }
    val (ahead, own) = rest.partition { after != null && it.answerLine == after.answerLine }
    val area = region.box
    fill(behind, before, after?.takeIf { it.line == before?.line }, area)
    fill(ahead, before?.takeIf { it.line == after?.line }, after, area)
    if (own.isEmpty()) return
    if (before != null && after != null && before.line == after.line) {
        fill(own, before, after, area)
    } else {
        ownLines(own, before, after, region)
    }
}

/** Puts lines that the recognition did not see between their neighbours, where glare hid them. */
private fun ownLines(
    words: List<Entry>,
    before: Entry?,
    after: Entry?,
    region: Region,
) {
    val area = region.box
    val top = before?.box?.bottom ?: area.top
    val bottom = after?.box?.top ?: area.bottom
    val parts = region.hidden.filter { middle(it) in top..bottom }
    var space = Box(area.left, top, area.right, bottom)
    if (parts.isNotEmpty()) {
        val hidden = parts.bounds()
        space = Box(hidden.left, maxOf(top, hidden.top), hidden.right, minOf(bottom, hidden.bottom))
    }
    if (space.bottom <= space.top) {
        fill(words, before, after, area)
        return
    }
    val lines = words.groupBy { it.answerLine }.entries.sortedBy { it.key }
    val height = (space.bottom - space.top) / lines.size
    val start = before?.line ?: (checkNotNull(after).line - 1)
    lines.forEachIndexed { index, line ->
        val lineTop = space.top + index * height
        line.value.forEach { it.line = start + (index + 1.0) / (lines.size + 1) }
        spread(line.value, Box(space.left, lineTop, space.right, lineTop + height))
    }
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
        line.value.forEach { it.line = index.toDouble() }
        spread(line.value, Box(area.left, top, area.right, top + height))
    }
}
