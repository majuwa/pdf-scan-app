package de.majuwa.android.pdfscan.draft

import org.junit.Assert.assertEquals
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
}
