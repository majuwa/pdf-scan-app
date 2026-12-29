package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val split = draft.update("a") { it.copy(quarterTurns = 1) }.split("a", "new")

        val (left, right) = split.pages.take(2)
        // Turned clockwise, the bottom of the photo is shown on the left.
        assertTrue(left.outline.topLeft.y > right.outline.topLeft.y)
        assertEquals(1, right.quarterTurns)
        assertTrue(left.outline.isValid() && right.outline.isValid())
    }

    @Test
    fun `a page too narrow to split stays as it is`() {
        val narrow = Quad(Point(0.45, 0.1), Point(0.53, 0.1), Point(0.53, 0.9), Point(0.45, 0.9))
        val scan = Draft().add(Page("a", narrow))

        assertNull(scan.pages[0].halves("new"))
        assertEquals(scan, scan.split("a", "new"))
    }
}
