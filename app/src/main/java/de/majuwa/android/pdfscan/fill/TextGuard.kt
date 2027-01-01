package de.majuwa.android.pdfscan.fill

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.fill.FillThresholds as Limits

/**
 * Those of [areas] that are far enough from every word of [texts] to be filled. [texts] are all that
 * is known to be printed on the page: the recognition and, when there is one, what models read.
 * [aspect] is the width of the page divided by its height. Without a single word nothing is filled,
 * because it cannot be told where text is hidden.
 */
fun awayFromText(
    areas: List<Box>,
    texts: List<PageText>,
    aspect: Double,
): List<Box> {
    val lines = texts.flatMap { it.lines }.filter { it.words.isNotEmpty() }
    if (lines.isEmpty()) return emptyList()
    val heights = lines.map { line -> union(line.words.map { it.box }).run { bottom - top } }.sorted()
    val height = heights[heights.size / 2]
    val words = lines.flatMap { line -> line.words.map { grown(it.box, Limits.WORD_MARGIN * height, aspect) } }
    val blocks =
        texts.flatMap { text ->
            text.lines
                .filter { it.words.isNotEmpty() }
                .groupBy { it.block }
                .values
                .map { block ->
                    grown(
                        union(
                            block.flatMap { line ->
                                line.words.map { it.box }
                            },
                        ),
                        Limits.BLOCK_MARGIN * height,
                        aspect,
                    )
                }
        }
    val taken = words + blocks
    return areas.filter { area -> taken.none { it.overlaps(area) } }
}

private fun union(boxes: List<Box>): Box =
    Box(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })

/** [margin] is a fraction of the page height; the same distance sideways is another fraction. */
private fun grown(
    box: Box,
    margin: Double,
    aspect: Double,
): Box = Box(box.left - margin / aspect, box.top - margin, box.right + margin / aspect, box.bottom + margin)
