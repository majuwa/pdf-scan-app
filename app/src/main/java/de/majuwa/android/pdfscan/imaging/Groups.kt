package de.majuwa.android.pdfscan.imaging

/** The connected groups of set tiles of a grid, diagonal neighbours included, that [joined] links. */
internal fun groups(
    set: BooleanArray,
    columns: Int,
    rows: Int,
    joined: (Int, Int) -> Boolean = { _, _ -> true },
): List<List<Int>> {
    val seen = BooleanArray(set.size)
    return set.indices.filter { set[it] }.mapNotNull { start ->
        if (seen[start]) return@mapNotNull null
        seen[start] = true
        val group = mutableListOf(start)
        var next = 0
        while (next < group.size) {
            val from = group[next++]
            forEachAround(from, columns, rows, 1) {
                if (set[it] && !seen[it] && joined(from, it)) {
                    seen[it] = true
                    group += it
                }
            }
        }
        group
    }
}

/** Calls [action] for every tile at most [radius] steps from [index], [index] included. */
internal inline fun forEachAround(
    index: Int,
    columns: Int,
    rows: Int,
    radius: Int,
    action: (Int) -> Unit,
) {
    val column = index % columns
    val row = index / columns
    for (y in maxOf(0, row - radius)..minOf(rows - 1, row + radius)) {
        for (x in maxOf(0, column - radius)..minOf(columns - 1, column + radius)) action(y * columns + x)
    }
}

/** The tiles around a group, at most [radius] steps away, that are not in [excluded]. */
internal fun around(
    group: List<Int>,
    excluded: BooleanArray,
    columns: Int,
    rows: Int,
    radius: Int,
): List<Int> {
    val found = LinkedHashSet<Int>()
    group.forEach { tile ->
        forEachAround(tile, columns, rows, radius) { if (!excluded[it]) found += it }
    }
    return found.toList()
}
