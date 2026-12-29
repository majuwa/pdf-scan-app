package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.RENDERER_VERSION
import org.junit.Assert.assertEquals
import org.junit.Test

class RenderKeyTest {
    private val page = Page("a")

    /** The text of the key as format version 2 wrote it: readings are stored under it. */
    @Test
    fun `the key of a page with one shot is unchanged`() {
        val outline =
            "{\"topLeft\":{\"x\":0.05,\"y\":0.05},\"topRight\":{\"x\":0.95,\"y\":0.05}," +
                "\"bottomRight\":{\"x\":0.95,\"y\":0.95},\"bottomLeft\":{\"x\":0.05,\"y\":0.95}}"

        assertEquals(
            "{\"photo\":\"a\",\"outline\":$outline,\"quarterTurns\":0,\"correction\":true,\"reduceGlare\":false," +
                "\"format\":{\"type\":\"a4\"},\"renderer\":$RENDERER_VERSION}",
            page.renderKey(PageFormat.A4),
        )
    }

    @Test
    fun `the key changes with every shot and its outline`() {
        val keys =
            listOf(
                page,
                page.copy(shots = listOf(Shot("b"))),
                page.copy(shots = listOf(Shot("b", Quad.DEFAULT))),
                page.copy(shots = listOf(Shot("b"), Shot("c"))),
                page.copy(shots = listOf(Shot("c"))),
            ).map { it.renderKey(PageFormat.A4) }

        assertEquals(keys.size, keys.distinct().size)
    }
}
