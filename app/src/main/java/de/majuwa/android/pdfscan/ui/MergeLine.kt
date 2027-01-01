package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.MatchLevel
import de.majuwa.android.pdfscan.imaging.MergeSummary

/** One line under the result about the shots of a page. Shots are numbered from 1, as shown. */
sealed interface MergeLine {
    data class Replaced(
        val areas: Int,
    ) : MergeLine

    /** Nothing was combined, although there is glare or a shot that would have been used. */
    data class Single(
        val shot: Int,
    ) : MergeLine

    /** The first shot has no glare, so nothing had to be replaced. */
    data object NotNeeded : MergeLine

    data class Unmatched(
        val shot: Int,
    ) : MergeLine

    /** Glare is left and there is room for another shot. */
    data object Advice : MergeLine
}

/**
 * What to say under the result. [merge] is null for a page with one shot, [glareLeft] whether the
 * finished page still has glare, [room] whether a shot can be added.
 */
fun mergeLines(
    merge: MergeSummary?,
    glareLeft: Boolean,
    room: Boolean,
): List<MergeLine> {
    val lines = mutableListOf<MergeLine>()
    if (merge != null) {
        val matched = merge.levels.any { it != MatchLevel.NOT_MATCHED }
        when {
            merge.replacedAreas > 0 -> lines += MergeLine.Replaced(merge.replacedAreas)
            merge.alone > 0 -> lines += MergeLine.Single(merge.alone + 1)
            matched && merge.glare -> lines += MergeLine.Single(1)
            matched -> lines += MergeLine.NotNeeded
        }
        merge.levels.forEachIndexed { index, level ->
            // The first shot is number 1, so the further ones start at 2.
            if (level == MatchLevel.NOT_MATCHED) lines += MergeLine.Unmatched(index + 2)
        }
    }
    if (glareLeft && room) lines += MergeLine.Advice
    return lines
}
