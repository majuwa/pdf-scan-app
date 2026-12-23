package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperCandidateTest {
    private fun candidateShare(page: TestPage): Double {
        val candidates = TileGrid.of(page.pixels, page.width, page.height).paperCandidates()
        return candidates.count { it }.toDouble() / candidates.size
    }

    @Test
    fun tilesCoverThePageIncludingTheRemainder() {
        val page = TestPage(width = 100, height = 30) { _, _ -> WARM }
        val grid = TileGrid.of(page.pixels, page.width, page.height)
        assertEquals(7, grid.columns)
        assertEquals(2, grid.rows)
        assertEquals((84 + 100) / 2.0 / 100, grid.tiles[6].u, 1e-9)
    }

    @Test
    fun blankPageIsAllPaper() {
        assertEquals(1.0, candidateShare(TestPage { _, _ -> WARM }), 0.0)
    }

    @Test
    fun sparseTextDoesNotHidePaper() {
        val page = TestPage { u, v -> if (isInk(u, v)) scaled(WARM, 0.15) else WARM }
        assertTrue(candidateShare(page) > 0.9)
    }

    @Test
    fun noisePhotoHasNoPaper() {
        val paint = noise()
        assertTrue(candidateShare(TestPage(paint = paint)) < 0.02)
    }

    @Test
    fun gradientPhotoIsPaperOnlyWhereItIsBrightAndOfThePaperColour() {
        // From a dark blue to a light orange.
        val page = TestPage { u, _ -> doubleArrayOf(0.05 + 0.9 * u, 0.1 + 0.6 * u, 0.4 + 0.1 * u) }
        val grid = TileGrid.of(page.pixels, page.width, page.height)
        val candidates = grid.paperCandidates()
        assertTrue(candidateShare(page) < 0.5)
        grid.tiles.forEachIndexed { index, tile -> if (tile.u < 0.4) assertTrue(!candidates[index]) }
    }

    @Test
    fun darkPageIsNotPaper() {
        assertEquals(0.0, candidateShare(TestPage { _, _ -> scaled(WARM, 0.3) }), 0.0)
    }

    @Test
    fun colouredAreaNextToPaperIsNotPaper() {
        val red = doubleArrayOf(0.8, 0.4, 0.35)
        val page = TestPage { u, _ -> if (u < 0.3) red else WARM }
        assertEquals(0.7, candidateShare(page), 0.05)
    }
}
