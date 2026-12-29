package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotAlignerTest {
    private val page = PrintedPage()

    private fun assertExact(
        shot: FurtherShot,
        firstLight: List<Spot> = emptyList(),
    ) {
        val found = align(page, shot, firstLight)
        val error = error(found.map, shot)
        val verified = found.blocks.count { it.verified }

        println("error $error, verified $verified of ${found.blocks.size}, ${found.level}")
        assertEquals(MatchLevel.EXACT, found.level)
        assertTrue("error $error", error <= 1.0)
    }

    private fun assertNotExact(shot: FurtherShot) {
        val found = align(page, shot)

        println("${found.level}, verified ${found.blocks.count { it.verified }} of ${found.blocks.size}")
        assertNotEquals(MatchLevel.EXACT, found.level)
    }

    @Test
    fun `a shifted shot is exact`() = assertExact(FurtherShot(page, moved(dx = 0.064, dy = -0.04)))

    @Test
    fun `a turned shot is exact`() = assertExact(FurtherShot(page, moved(degrees = 5.0)))

    @Test
    fun `a shot of another size is exact`() = assertExact(FurtherShot(page, moved(scale = 0.92)))

    @Test
    fun `a slightly bent page is exact`() = assertExact(FurtherShot(page, moved(dx = 0.01), bend = 0.004))

    @Test
    fun `glare in both shots and noise do not stop the alignment`() =
        assertExact(
            FurtherShot(page, moved(dx = 0.02, degrees = 1.0), spots = listOf(Spot(0.7, 0.7)), noise = 8),
            firstLight = listOf(Spot(0.3, 0.3)),
        )

    @Test
    fun `the same input gives the same result`() {
        val shot = FurtherShot(page, moved(dx = 0.03, degrees = 2.0))
        val first = DoubleArray(2)
        val second = DoubleArray(2)

        align(page, shot).map.map(0.3, 0.7, first)
        align(page, shot).map.map(0.3, 0.7, second)

        assertEquals(first[0], second[0], 0.0)
        assertEquals(first[1], second[1], 0.0)
    }

    @Test
    fun `another page does not match`() {
        val found = align(page, FurtherShot(PrintedPage(seed = 99)))

        assertEquals(MatchLevel.NOT_MATCHED, found.level)
    }

    @Test
    fun `a blank page does not match`() {
        assertEquals(MatchLevel.NOT_MATCHED, align(page, FurtherShot(PrintedPage(blank = true))).level)
    }

    @Test
    fun `a shift beyond the search is never exact`() {
        // 4 lines of 40 pixels, then far beyond the 10 percent that the coarse search reaches.
        assertNotExact(FurtherShot(page, moved(dy = 0.2)))
        assertNotExact(FurtherShot(page, moved(dy = 0.35)))
    }

    @Test
    fun `equal lines are not combined when shifted by one line`() {
        val lines = PrintedPage(repeated = true)
        val oneLine = 40.0 / PAGE_HEIGHT * 0.83

        val found = align(lines, FurtherShot(lines, moved(dy = oneLine)))
        val shot = FurtherShot(lines, moved(dy = oneLine))

        println("repeated: ${found.level}, error ${error(found.map, shot)}")
        assertTrue(found.level != MatchLevel.EXACT || error(found.map, shot) <= 1.0)
    }

    @Test
    fun `a page bent beyond the search is never exact`() {
        assertNotExact(FurtherShot(page, bend = 0.05))
    }

    @Test
    fun `a shot whose outline is that of more than the page is matched from the first outline`() {
        // The found sheet is the whole spread; the page is its left half.
        val spread = Quad(Point(0.1, 0.08), Point(1.7, 0.09), Point(1.69, 0.91), Point(0.11, 0.92))
        val shot = FurtherShot(page, moved(dx = 0.02))
        val input = input(shot, Homography(spread))

        assertEquals(MatchLevel.NOT_MATCHED, ShotAligner(input).align().level)
        val found = ShotAligner(input).alignFrom(listOf(Homography(FIRST_QUAD)))

        assertEquals(MatchLevel.EXACT, found.level)
        assertTrue(error(found.map, shot) <= 1.0)
    }

    @Test
    fun `a shot that is turned by a quarter is matched`() {
        val corners = FIRST_QUAD.corners
        val shot = FurtherShot(page, Quad(corners[1], corners[2], corners[3], corners[0]))
        val input = input(shot, Homography(FIRST_QUAD))

        assertEquals(MatchLevel.NOT_MATCHED, ShotAligner(input).align().level)
        val found = ShotAligner(input).alignFrom(emptyList())

        assertEquals(MatchLevel.EXACT, found.level)
        assertTrue(error(found.map, shot) <= 1.0)
    }

    @Test
    fun `another page does not match from any start`() {
        val input = input(FurtherShot(PrintedPage(seed = 99)), Homography(FIRST_QUAD))

        assertEquals(MatchLevel.NOT_MATCHED, ShotAligner(input).alignFrom(emptyList()).level)
    }

    private fun input(
        shot: FurtherShot,
        start: PageMap,
    ): AlignmentInput {
        val glare = glareOf(analysisPixels { u, v -> page.at(u, v) })
        return AlignmentInput(page.reference(), shot.photo, start, glare) { glareOf(through(shot.photo, it)) }
    }
}
