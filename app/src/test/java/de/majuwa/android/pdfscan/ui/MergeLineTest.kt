package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.MatchLevel
import de.majuwa.android.pdfscan.imaging.MergeSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeLineTest {
    private val exact = listOf(MatchLevel.EXACT)

    @Test
    fun `replaced areas and glare that is left`() {
        val lines = mergeLines(MergeSummary(exact, 2, glare = true), glareLeft = true, room = true)

        assertEquals(listOf(MergeLine.Replaced(2), MergeLine.Advice), lines)
    }

    @Test
    fun `the shot that is used alone is named`() {
        assertEquals(
            listOf(MergeLine.Single(2)),
            mergeLines(MergeSummary(exact, 0, alone = 1, glare = true), glareLeft = false, room = true),
        )
        assertEquals(
            listOf(MergeLine.Single(1)),
            mergeLines(MergeSummary(exact, 0, glare = true), glareLeft = true, room = false),
        )
        assertEquals(
            listOf(MergeLine.NotNeeded),
            mergeLines(MergeSummary(exact, 0), glareLeft = false, room = true),
        )
    }

    @Test
    fun `shots that do not match are named`() {
        val merge = MergeSummary(listOf(MatchLevel.NOT_MATCHED, MatchLevel.NOT_MATCHED), 0, glare = true)

        assertEquals(
            listOf(MergeLine.Unmatched(2), MergeLine.Unmatched(3)),
            mergeLines(merge, glareLeft = true, room = false),
        )
    }

    @Test
    fun `a page with one shot gets only the advice, and only with glare`() {
        assertEquals(listOf(MergeLine.Advice), mergeLines(null, glareLeft = true, room = true))
        assertEquals(emptyList<MergeLine>(), mergeLines(null, glareLeft = false, room = true))
    }
}
