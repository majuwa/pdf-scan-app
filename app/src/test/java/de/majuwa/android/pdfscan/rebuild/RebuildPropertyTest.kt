package de.majuwa.android.pdfscan.rebuild

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val PAGES = 40

private val NEIGHBOURS = (-1..1).flatMap { dy -> (-1..1).map { it to dy } }

private val WORDS =
    listOf("Die", "Vogel", "ziehen", "über", "Jagd.", "Gold,", "Mühle", "1987", "am", "Fluß", "Karte", "i", "Nun")

/** Over many pages with words and things that are no words: nothing is painted away that was not retyped. */
class RebuildPropertyTest {
    private fun random(seed: Int): DrawnPage {
        val random = Random(seed)
        val page = DrawnPage()
        repeat(12) { line ->
            val words = List(random.nextInt(1, 5)) { WORDS.random(random) }.joinToString(" ")
            page.line(words, 80 + line * 75, size = random.nextDouble(24.0, 44.0), block = line / 4)
        }
        repeat(60) {
            val shade = grey(random.nextInt(20, 232))
            val x = random.nextInt(PAGE_WIDTH)
            val y = random.nextInt(PAGE_HEIGHT)
            when (random.nextInt(4)) {
                0 -> page.fill(x, y, random.nextInt(2, 6), random.nextInt(2, 6), shade)
                1 -> page.fill(x, y, random.nextInt(20, 300), random.nextInt(1, 4), shade)
                2 -> page.fill(x, y, random.nextInt(1, 4), random.nextInt(20, 100), shade)
                else -> page.fill(x, y, random.nextInt(3, 9), random.nextInt(8, 20), shade)
            }
        }
        return page
    }

    @Test
    fun `every painted pixel is blank paper or lies in the box of a retyped word`() {
        var retypedPages = 0
        repeat(PAGES) { seed ->
            val page = random(seed)
            val result = page.plan() as? RebuildResult.Retyped ?: return@repeat
            retypedPages++
            val painted = page.painted(result)
            val words = result.wordRectangles()
            assertEquals(result.typed().size, words.size)
            painted.indices.forEach { index ->
                if (painted[index] == page.pixels[index]) return@forEach
                val x = index % PAGE_WIDTH
                val y = index / PAGE_WIDTH
                val inWord = words.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
                if (!inWord) assertTrue("seed $seed at $x, $y", !isInk(page.pixels[index]))
            }
        }
        assertTrue(retypedPages > PAGES / 2)
    }

    @Test
    fun `no foreign ink is painted away, apart from what touches a retyped word`() {
        repeat(PAGES) { seed ->
            val page = random(seed)
            val result = page.plan() as? RebuildResult.Retyped ?: return@repeat
            val painted = page.painted(result)
            result.wordRectangles().forEach { rect ->
                val inside =
                    (rect.top until rect.bottom).flatMap { y ->
                        (rect.left until rect.right).map { y * PAGE_WIDTH + it }
                    }
                val own = inside.map { page.owner[it] }.filter { it > 0 }.toSet()
                assertEquals("seed $seed, $rect holds one word", 1, own.size)
                // Foreign ink inside must touch the ink of the word: apart from it, it would be a mark too many.
                val foreign = inside.count { page.owner[it] == FOREIGN && isInk(page.pixels[it]) && !touches(page, it) }
                assertTrue("seed $seed, $rect has $foreign lone pixels", foreign <= 1)
            }
            assertTrue(painted.size == page.pixels.size)
        }
    }

    /** Whether the pixel belongs to a connected patch of ink that reaches the ink of a word. */
    private fun touches(
        page: DrawnPage,
        start: Int,
    ): Boolean {
        val seen = hashSetOf(start)
        val open = ArrayDeque(listOf(start))
        while (open.isNotEmpty()) {
            val at = open.removeFirst()
            if (page.owner[at] > 0) return true
            val x = at % PAGE_WIDTH
            val y = at / PAGE_WIDTH
            NEIGHBOURS
                .map { (dx, dy) -> x + dx to y + dy }
                .filter { (nx, ny) -> nx in 0 until PAGE_WIDTH && ny in 0 until PAGE_HEIGHT }
                .map { (nx, ny) -> ny * PAGE_WIDTH + nx }
                .filter { isInk(page.pixels[it]) && seen.add(it) }
                .forEach(open::add)
        }
        return false
    }
}
