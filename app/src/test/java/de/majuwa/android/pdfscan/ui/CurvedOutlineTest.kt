package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.edgeMiddle
import de.majuwa.android.pdfscan.render.Orientation
import de.majuwa.android.pdfscan.render.storedRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurvedOutlineTest {
    private val square = Quad(Point(0.2, 0.2), Point(0.8, 0.2), Point(0.8, 0.8), Point(0.2, 0.8))

    private val frame = PhotoFrame(100, 100, 100, 100, 0f, 0)

    @Test
    fun `the handle in the middle of an edge is found and bends it`() {
        val handle = frame.handleAt(square, square.bendableEdges(0), 50f, 21f, 5f)

        assertEquals(Handle.Middle(0), handle)
        val bent = square.moved(Handle.Middle(0), Point(0.5, 0.15))
        assertEquals(0.15, bent.edgeMiddle(0).y, 1e-9)
        assertEquals(null, frame.handleAt(square, square.bendableEdges(0), 21f, 50f, 5f))
        assertEquals(Handle.Corner(0), frame.handleAt(square, square.bendableEdges(0), 21f, 21f, 5f))
    }

    @Test
    fun `the handles follow the turn of the page and stay on curved edges`() {
        assertEquals(listOf(0, 2), square.bendableEdges(0))
        assertEquals(listOf(1, 3), square.bendableEdges(1))
        assertEquals(listOf(0, 1, 3), square.moved(Handle.Middle(0), Point(0.5, 0.15)).bendableEdges(1))
    }

    @Test
    fun `a move that folds the page is refused`() {
        assertEquals(square, square.moved(Handle.Middle(0), Point(0.5, 0.9)))
    }

    @Test
    fun `the decoded region holds the whole curve in every orientation`() {
        val bent = square.moved(Handle.Middle(0), Point(0.5, 0.1))
        for (orientation in Orientation.entries) {
            val region = storedRegion(bent, orientation, 1000, 1000)
            val top = orientation.toStored(bent.edgeMiddle(0))
            assertTrue("$orientation $region", top.x * 1000 >= region.left && top.x * 1000 <= region.right)
            assertTrue("$orientation $region", top.y * 1000 >= region.top && top.y * 1000 <= region.bottom)
        }
    }
}
