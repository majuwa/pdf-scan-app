package de.majuwa.android.pdfscan.imaging

import de.majuwa.android.pdfscan.imaging.PaperThresholds as Limits

/**
 * Removes the candidates that a brightness step separates from the paper. A flat mid-tone area,
 * for example in a printed photo, looks like paper on its own. Its border fails the test against
 * the surroundings, so it is a region of its own that is clearly darker than the nearest paper.
 */
internal fun TileGrid.withoutSteps(candidates: BooleanArray): BooleanArray {
    val regions = regions(candidates)
    if (regions.size < 2) return candidates

    fun brightness(region: List<Int>) = region.map { tiles[it].luma }.toDoubleArray().median()

    // The paper to start from: the brightest region that is not tiny next to the largest.
    val smallest = Limits.MAIN_REGION_SHARE * regions.maxOf { it.size }
    val main = regions.filter { it.size >= smallest }.maxBy(::brightness)
    val paper = BooleanArray(candidates.size)
    main.forEach { paper[it] = true }

    // Accepted regions are paper for the next round, so that the light may fall off step by step.
    var others = regions.filter { it !== main }
    do {
        val nearest = Nearest(columns, rows, paper)
        val (accepted, rejected) = others.partition { isLit(it, nearest) }
        accepted.forEach { region -> region.forEach { paper[it] = true } }
        others = rejected
    } while (accepted.isNotEmpty())
    return paper
}

/** Whether a region is about as bright as the nearest paper, allowing for the light falloff in between. */
private fun TileGrid.isLit(
    region: List<Int>,
    nearest: Nearest,
): Boolean {
    val distance = region.minOf { nearest.distance[it] }
    val shares =
        region
            .filter { nearest.distance[it] <= distance + 1 }
            .map { tiles[it].luma / tiles[nearest.source[it]].luma }
            .toDoubleArray()
    return shares.median() >= Limits.MIN_SHARE_OF_SURROUNDINGS - Limits.FALLOFF_PER_TILE * distance
}

/** The connected groups of set tiles, diagonal neighbours included. */
private fun TileGrid.regions(set: BooleanArray): List<List<Int>> {
    val seen = BooleanArray(set.size)
    return set.indices.filter { set[it] }.mapNotNull { start ->
        if (seen[start]) return@mapNotNull null
        seen[start] = true
        val region = mutableListOf(start)
        var next = 0
        while (next < region.size) {
            forEachNeighbour(region[next++], columns, rows) {
                if (set[it] && !seen[it]) {
                    seen[it] = true
                    region += it
                }
            }
        }
        region
    }
}

/** For every tile the closest set tile and the number of tile steps to it. */
private class Nearest(
    columns: Int,
    rows: Int,
    set: BooleanArray,
) {
    val source = IntArray(set.size) { if (set[it]) it else -1 }
    val distance = IntArray(set.size)

    init {
        val queue = set.indices.filterTo(ArrayList(set.size)) { set[it] }
        var next = 0
        while (next < queue.size) {
            val from = queue[next++]
            forEachNeighbour(from, columns, rows) {
                if (source[it] < 0) {
                    source[it] = source[from]
                    distance[it] = distance[from] + 1
                    queue += it
                }
            }
        }
    }
}

private inline fun forEachNeighbour(
    index: Int,
    columns: Int,
    rows: Int,
    action: (Int) -> Unit,
) {
    val column = index % columns
    val row = index / columns
    for (y in maxOf(0, row - 1)..minOf(rows - 1, row + 1)) {
        for (x in maxOf(0, column - 1)..minOf(columns - 1, column + 1)) {
            if (x != column || y != row) action(y * columns + x)
        }
    }
}
