package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionsTest {
    @Test
    fun `difficult lines of one block make one area across the column`() {
        val text =
            page(
                line("klar und deutlich", 0.10),
                line("kaum zu lesen", 0.13, confidence = 0.3f),
                line("auch nicht gut", 0.16, confidence = 0.3f),
                line("andere Spalte", 0.19, block = 1, confidence = 0.3f),
            )

        val regions = chooseRegions(text, emptyList(), emptyList())

        assertEquals(listOf(listOf(1, 2), listOf(3)), regions.map { it.region.lines })
        assertTrue(regions.none { it.skipped })
        assertEquals(0.1, regions[0].region.box.left, 1e-9)
    }

    @Test
    fun `glare without words is an area of its own, glare on lines is read with them`() {
        val text = page(line("unter Glanz", 0.1), line("frei davon", 0.3))
        val onText = Box(0.1, 0.09, 0.5, 0.13)
        val alone = Box(0.2, 0.6, 0.4, 0.7)

        val regions = chooseRegions(text, listOf(onText, alone), listOf(onText, alone))

        assertEquals(listOf(listOf(0), emptyList()), regions.map { it.region.lines })
        assertEquals(alone, regions[1].region.box)
    }

    @Test
    fun `a page is never uploaded as a whole`() {
        val whole = Box(0.0, 0.0, 1.0, 1.0)

        val regions = chooseRegions(page(), listOf(whole), listOf(whole))

        assertTrue(regions.single().skipped)
    }

    @Test
    fun `at most twelve areas and 60 percent of a page are read`() {
        val small = (0 until 14).map { Box(0.1, it * 0.07, 0.2, it * 0.07 + 0.02) }
        assertEquals(12, chooseRegions(page(), small, small).count { !it.skipped })

        val large = (0 until 4).map { Box(0.0, it * 0.25, 1.0, it * 0.25 + 0.2) }
        val regions = chooseRegions(page(), large, large)
        assertEquals(listOf(false, false, false, true), regions.map { it.skipped })
        assertTrue(regions.filterNot { it.skipped }.sumOf { it.region.box.area } <= MAX_PAGE_PART + 1e-9)
    }

    @Test
    fun `a long block is divided`() {
        val text = page(*(0 until 20).map { line("schwer", 0.02 * it, confidence = 0.3f) }.toTypedArray())

        val regions = chooseRegions(text, emptyList(), emptyList())

        assertEquals(listOf(12, 8), regions.map { it.region.lines.size })
        assertFalse(regions.any { it.skipped })
    }

    @Test
    fun `glare whose box reaches over a clear word uploads only its covered parts`() {
        val text = page(line("klar", 0.3))
        val box = Box(0.05, 0.1, 0.95, 0.5)
        val parts = listOf(Box(0.05, 0.1, 0.5, 0.2), Box(0.92, 0.2, 0.95, 0.5))

        val region = chooseRegions(text, listOf(box), parts).single().region

        assertEquals(parts, region.keep)
        assertTrue(region.lines.isEmpty())
    }
}
