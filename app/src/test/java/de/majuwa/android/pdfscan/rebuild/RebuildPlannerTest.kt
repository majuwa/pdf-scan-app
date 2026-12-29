package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.text.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TEXT = "Die Vogelzug Karte"

class RebuildPlannerTest {
    /** A page with a first line that is always fine, so that the page is retyped at all. */
    private fun page(vararg more: DrawnPage.() -> Unit) =
        DrawnPage().apply {
            line("Ein langer Anfang", 120)
            more.forEach { it() }
        }

    private val first = listOf("Ein", "langer", "Anfang")

    private fun DrawnPage.retyped(glare: List<Box> = emptyList()) = plan(glare) as RebuildResult.Retyped

    /** Whether every drawn pixel of the given owner is as it was after painting. */
    private fun DrawnPage.stays(
        owner: Int,
        result: RebuildResult.Retyped = retyped(),
    ): Boolean {
        val painted = painted(result)
        val own = this.owner.indices.filter { this.owner[it] == owner }
        assertTrue(own.isNotEmpty())
        return own.all { painted[it] == pixels[it] }
    }

    /** Whether the given word of the second line is left as picture, the first line being retyped. */
    private fun assertPictured(
        page: DrawnPage,
        word: Int = 0,
        glare: List<Box> = emptyList(),
    ) {
        val result = page.retyped(glare)
        val target = page.text.lines[1].words[word]
        val line = result.set.lines[1]
        assertEquals(null, line.words[word].face)
        assertTrue(target.text, page.stays(page.number(1, word), result))
        assertEquals(first, result.typed().take(first.size))
    }

    @Test
    fun `words on plain paper are retyped at their place, size and baseline, and painted white`() {
        val page = page({ line("Größe über alles", 200) })

        val result = page.retyped()

        assertEquals(first + listOf("Größe", "über", "alles"), result.typed())
        assertEquals(0, result.pictured)
        result.set.lines.forEachIndexed { index, line ->
            line.words.forEach {
                val face = checkNotNull(it.face)
                assertEquals(40.0, face.size * PAGE_HEIGHT, 2.0)
                assertEquals(1.0, face.stretch, 0.07)
                assertEquals(0, face.colour)
                assertEquals(if (index == 0) 120.0 else 200.0, it.baseline * PAGE_HEIGHT, 1.5)
            }
        }
        val painted = page.painted(result)
        assertTrue(painted.all { it == WHITE })
    }

    @Test
    fun `a slanted line keeps its slope and a coloured heading its colour`() {
        val red = (0xFF shl 24) or 0xB01010
        val page = page({ line("Jagd nach Gold", 200, colour = red, slope = 0.02) })

        val words =
            page
                .retyped()
                .set.lines[1]
                .words

        words.forEach {
            assertEquals(0xB01010, checkNotNull(it.face).colour)
            assertEquals(200 + (it.left * PAGE_WIDTH - 60) * 0.02, it.baseline * PAGE_HEIGHT, 2.5)
        }
    }

    @Test
    fun `an uncertain word stays a picture between certain ones`() {
        val page = page({ line(TEXT, 200) })
        page.change(1, 1) { it.copy(confidence = 0.7f) }

        assertPictured(page, word = 1)
        assertEquals(first + listOf("Die", "Karte"), page.retyped().typed())
    }

    @Test
    fun `a word that a model doubts and a word that was put back stay pictures`() {
        val page = page({ line(TEXT, 200) })

        val doubted = page.plan(certain = { line, word -> line != 1 || word != 2 })
        val put =
            page.plan(
                keep =
                    listOf(
                        page.text.lines[1]
                            .words[0]
                            .box,
                    ),
            )

        assertEquals(first + listOf("Die", "Vogelzug"), doubted.typed())
        assertEquals(first + listOf("Vogelzug", "Karte"), put.typed())
        assertTrue(page.stays(page.number(1, 0), put as RebuildResult.Retyped))
    }

    @Test
    fun `a line that was not recognised stays`() {
        val page = page({ line(TEXT, 200) })
        val missed = page.number(1, 1)
        page.forgetLine(1)

        assertTrue(page.stays(missed))
    }

    @Test
    fun `a lost full stop, hyphen or footnote sign keeps the word as picture`() {
        listOf("Vogelzug." to "Vogelzug", "Nord-West" to "NordWest", "Karte*" to "Karte", "Wort2" to "Wort")
            .forEach { (printed, read) -> assertPictured(page({ line(printed, 200, read = read) })) }
        assertEquals(first + "Vogelzug.", page({ line("Vogelzug.", 200) }).plan().typed())
    }

    @Test
    fun `umlaut dots that are read as none, or read where none are, keep the word as picture`() {
        assertPictured(page({ line("Mütter", 200, read = "Mutter") }))
        assertPictured(page({ line("Mutter", 200, read = "Mütter") }))
    }

    @Test
    fun `a word with a missing letter or part fails by its width`() {
        assertPictured(page({ line("Vogelzugkarte", 200, read = "Vogel") }))
    }

    @Test
    fun `a small mark beside a word is not painted away with it`() {
        // A dot just right of the word, inside the reach of its box.
        val page = page({ line("Karte", 200) })
        val box =
            page.text.lines[1]
                .words[0]
                .box
        val right = (box.right * PAGE_WIDTH).toInt()
        page.fill(right + 3, 195, 4, 4)

        val result = page.retyped()
        val painted = page.painted(result)

        assertTrue(
            page.owner.indices
                .filter { page.owner[it] == FOREIGN }
                .all { painted[it] == page.pixels[it] },
        )
    }

    @Test
    fun `underlined, struck and table words stay pictures`() {
        val underlined = page({ line("Karte", 200) }, { fill(50, 200, 130, 2) })
        val struck = page({ line("Karte", 200) }, { fill(50, 190, 130, 2) })
        val table = page({ line("Karte", 200) }, { fill(20, 200, 760, 2) })

        assertPictured(underlined)
        assertPictured(struck)
        assertPictured(table)
    }

    @Test
    fun `an underline apart from its word stays in the picture`() {
        val page = page({ line("Karte", 200) }, { fill(50, 210, 130, 2) })

        assertTrue(page.stays(FOREIGN))
    }

    @Test
    fun `text in a tinted box stays a picture with its box`() {
        val page = page()
        page.fill(40, 150, 400, 90, grey(215))
        page.line(TEXT, 200)
        val result = page.retyped()

        assertEquals(first, result.typed())
        val painted = page.painted(result)
        for (y in 150 until 240) {
            for (x in 40 until 440) assertEquals(page.pixels[y * PAGE_WIDTH + x], painted[y * PAGE_WIDTH + x])
        }
    }

    @Test
    fun `pale print over a word keeps the word, and pale print elsewhere stays`() {
        val over = page({ line("Karte", 200) })
        val box =
            over.text.lines[1]
                .words[0]
                .box
        over.fill((box.left * PAGE_WIDTH).toInt() + 32, (box.top * PAGE_HEIGHT).toInt() + 1, 20, 3, grey(225))
        val elsewhere = page({ fill(300, 600, 90, 3, grey(227)) })

        assertPictured(over)
        assertTrue(elsewhere.stays(FOREIGN))
    }

    @Test
    fun `a single dot and a thin pale line on blank paper stay`() {
        val page = page({ fill(400, 500, 2, 2) }, { fill(100, 700, 500, 1, grey(225)) })

        assertTrue(page.stays(FOREIGN))
    }

    @Test
    fun `glare keeps the words under it and the paper it covers`() {
        val page = page({ line(TEXT, 200) })
        val word =
            page.text.lines[1]
                .words[1]
                .box
        val spot = Box(0.5, 0.6, 0.6, 0.65)

        assertPictured(page, word = 1, glare = listOf(word))

        val painted = page.painted(page.retyped(listOf(spot)))
        assertEquals(PAPER, painted[(0.62 * PAGE_HEIGHT).toInt() * PAGE_WIDTH + (0.55 * PAGE_WIDTH).toInt()])
        assertEquals(WHITE, painted[900 * PAGE_WIDTH + 400])
    }

    @Test
    fun `a photo keeps every pixel, also a light sky at its edge, and words that touch it`() {
        val page = page({ line("Karte", 395) })
        // A light sky above a dark ground, with a light spot inside.
        page.fill(40, 400, 500, 120, grey(232))
        page.fill(40, 520, 500, 260, grey(90))
        page.fill(200, 600, 80, 60, grey(250))

        val result = page.retyped()
        val painted = page.painted(result)

        for (y in 400 until 780) {
            for (x in 40 until 540) assertEquals(page.pixels[y * PAGE_WIDTH + x], painted[y * PAGE_WIDTH + x])
        }
        assertEquals(first, result.typed())
    }

    @Test
    fun `a page that is mostly picture or has no certain word stays the page image`() {
        val picture = page({ fill(20, 200, 760, 880, grey(90)) })
        val unsure = DrawnPage().apply { line(TEXT, 120, confidence = 0.5f) }

        assertEquals(RebuildResult.PageImage(Fallback.PICTURES), picture.plan())
        assertEquals(RebuildResult.PageImage(Fallback.NO_WORDS), unsure.plan())
    }

    @Test
    fun `signs without a letter or digit stay pictures`() {
        assertPictured(page({ line("-", 200) }))
    }
}
