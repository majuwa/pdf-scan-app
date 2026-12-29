package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.GLARE_VERSION
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val A4 = PageFormat.A4

class RebuildTest {
    private val page = Page("a", shots = listOf(Shot("b"))).retype(true, A4)
    private val box = Box(0.1, 0.1, 0.2, 0.12)

    @Test
    fun `the approval counts for the page as it was seen`() {
        assertNotNull(page.activeRebuild(A4))
        assertNull(page.retype(false, A4).activeRebuild(A4))
    }

    @Test
    fun `everything that changes the picture ends the approval`() {
        val moved = Quad.DEFAULT.copy(topLeft = Point(0.1, 0.1))

        listOf(
            page.copy(outline = moved),
            page.copy(quarterTurns = 1),
            page.copy(correction = false),
            page.copy(reduceGlare = true),
            page.copy(shots = emptyList()),
            page.copy(shots = listOf(Shot("c"))),
            page.copy(shots = listOf(Shot("b", Quad.DEFAULT))),
        ).forEach { assertNull(it.activeRebuild(A4)) }
        assertNull(page.activeRebuild(PageFormat.A5))
    }

    @Test
    fun `halves of a split page start as page images`() {
        val (left, right) = checkNotNull(page.halves("new"))

        assertNull(left.rebuild)
        assertNull(right.rebuild)
    }

    @Test
    fun `halves of a split page are not filled until it is asked for`() {
        val (left, right) = checkNotNull(page.copy(fillBackground = true).halves("new"))

        assertFalse(left.fillBackground)
        assertFalse(right.fillBackground)
    }

    @Test
    fun `a word is put back and retyped again, and stays put back while the shape is the same`() {
        val kept = page.toggleKept(box)

        assertEquals(listOf(box), kept.rebuild?.keep)
        assertEquals(emptyList<Box>(), kept.toggleKept(box).rebuild?.keep)
        val relit = kept.copy(reduceGlare = true, correction = false)
        assertEquals(listOf(box), relit.retype(true, A4).rebuild?.keep)
        assertFalse(relit.losesPutBack(A4))
    }

    @Test
    fun `a change of the shape forgets the words that were put back, and says so before`() {
        val kept = page.toggleKept(box)
        val moved = Quad.DEFAULT.copy(topLeft = Point(0.1, 0.1))

        listOf(kept.copy(quarterTurns = 1), kept.copy(outline = moved), kept.copy(shots = emptyList())).forEach {
            assertTrue(it.losesPutBack(A4))
            assertEquals(emptyList<Box>(), it.retype(true, A4).rebuild?.keep)
        }
        assertTrue(kept.losesPutBack(PageFormat.A5))
    }

    @Test
    fun `the approval names the glare detection, which decides what is retyped`() {
        assertTrue("|$GLARE_VERSION|" in page.rebuildKey(A4))
    }
}
