package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DraftTest {
    private val draft = Draft().add(Page("a")).add(Page("b")).add(Page("c"))

    private fun Draft.photos() = pages.map { it.photo }

    @Test
    fun addsAtTheEnd() {
        assertEquals(listOf("a", "b", "c"), draft.photos())
    }

    @Test
    fun movesOnePosition() {
        assertEquals(listOf("a", "c", "b"), draft.move("c", -1).photos())
        assertEquals(listOf("b", "a", "c"), draft.move("a", 1).photos())
    }

    @Test
    fun theFirstPageCannotMoveEarlierAndTheLastNotLater() {
        assertEquals(draft, draft.move("a", -1))
        assertEquals(draft, draft.move("c", 1))
        assertEquals(draft, draft.move("missing", 1))
    }

    @Test
    fun deletesOnePage() {
        assertEquals(listOf("a", "c"), draft.delete("b").photos())
    }

    @Test
    fun updatesOnlyTheNamedPage() {
        val updated = draft.update("b") { it.copy(quarterTurns = 1, correction = false) }

        assertEquals(listOf(Page("a"), Page("b", quarterTurns = 1, correction = false), Page("c")), updated.pages)
    }

    @Test
    fun `splitting makes two pages of one photo, the left half first`() {
        val split = draft.split("b", "new")

        assertEquals(listOf("a", "b", "new", "c"), split.pages.map { it.id })
        assertEquals(listOf("a", "b", "b", "c"), split.photos())
        val (left, right) = split.pages.subList(1, 3).map { it.outline }
        assertEquals(left.topRight, right.topLeft)
        assertEquals(left.bottomRight, right.bottomLeft)
        assertTrue(left.topLeft.x < right.topLeft.x && left.isValid() && right.isValid())
    }

    @Test
    fun `a turned page is split into the halves that are shown left and right`() {
        val outline = Quad(Point(0.1, 0.2), Point(0.9, 0.2), Point(0.9, 0.8), Point(0.1, 0.8))
        // The area of each half, as x and y ranges of the photo: turned clockwise, the bottom is left.
        val expected =
            mapOf(
                1 to listOf("0.1 0.9 0.5 0.8", "0.1 0.9 0.2 0.5"),
                2 to listOf("0.5 0.9 0.2 0.8", "0.1 0.5 0.2 0.8"),
                3 to listOf("0.1 0.9 0.2 0.5", "0.1 0.9 0.5 0.8"),
            )
        for ((turns, areas) in expected) {
            val halves = checkNotNull(Page("a", outline, turns).halves("new")).toList()

            val found =
                halves.map { page ->
                    val xs = page.outline.corners.map { it.x }
                    val ys = page.outline.corners.map { it.y }
                    String.format(Locale.ROOT, "%.1f %.1f %.1f %.1f", xs.min(), xs.max(), ys.min(), ys.max())
                }
            assertEquals("turns $turns", areas, found)
            assertTrue(halves.all { it.quarterTurns == turns && it.outline.isValid() })
        }
    }

    @Test
    fun `splitting splits the outline of every shot and shares the files`() {
        val outline = Quad(Point(0.1, 0.2), Point(0.9, 0.2), Point(0.9, 0.8), Point(0.1, 0.8))
        val narrow = Quad(Point(0.45, 0.1), Point(0.53, 0.1), Point(0.53, 0.9), Point(0.45, 0.9))
        val page = Page("a", outline, shots = listOf(Shot("b", outline), Shot("c", narrow)))

        val (left, right) = checkNotNull(page.halves("new"))

        assertEquals(listOf("a", "b", "c"), left.photos)
        assertEquals(left.photos, right.photos)
        assertEquals(left.outline, left.shots[0].outline)
        assertEquals(right.outline, right.shots[0].outline)
        // An outline that cannot be split is dropped.
        assertNull(left.shots[1].outline)
        assertNull(right.shots[1].outline)
    }

    @Test
    fun `a page too narrow to split stays as it is`() {
        val narrow = Quad(Point(0.45, 0.1), Point(0.53, 0.1), Point(0.53, 0.9), Point(0.45, 0.9))
        val scan = Draft().add(Page("a", narrow))

        assertNull(scan.pages[0].halves("new"))
        assertEquals(scan, scan.split("a", "new"))
    }
}
