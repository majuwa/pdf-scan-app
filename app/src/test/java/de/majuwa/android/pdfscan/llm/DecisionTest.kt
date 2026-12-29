package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val EVERYWHERE = listOf(Box(0.0, 0.0, 1.0, 1.0))

class DecisionTest {
    private fun read(
        base: PageText,
        vararg contents: String,
        glare: List<Box> = emptyList(),
    ): ModelPage {
        val region =
            Region(
                base.lines.indices.toList(),
                base.lines.flatMap { line -> line.words.map { it.box } },
            )
        val answers = contents.mapIndexed { i, text -> Answer(Step.entries[i], "m", text, "stop") }
        return ModelPage("key", base, glare, listOf(RegionReading(region, answers)), started = true)
    }

    private fun ModelPage.result() = decide(base, glare, regions.single())

    private fun RegionResult.text() = words.joinToString(" ") { it.word.text }

    private fun RegionResult.listed() = words.filter { it.listed }.map { it.word.text }

    @Test
    fun `equal unmarked readings are accepted and replace doubtful recognition`() {
        val base = page(line("Die Vögel ziehen", 0.1, confidence = 0.3f))

        val result = checkNotNull(read(base, "Die Vögel ziehen", "Die Vögel ziehen").result())

        assertFalse(result.open)
        assertEquals("Die Vögel ziehen", result.text())
        assertEquals(emptyList<String>(), result.listed())
    }

    @Test
    fun `a shared mistake that is marked is escalated and settled only by an agreeing reading`() {
        val base = page(line("Die Schw ziehen", 0.1, confidence = 0.3f))
        val two = read(base, "Die [g:Schwäne] ziehen", "Die [g:Schwäne] ziehen")
        assertTrue(checkNotNull(two.result()).open)
        assertEquals(Step.SONNET, two.nextStep(two.regions[0], false, emptySet()))

        // The stronger model reads something that nobody read without a mark: not settled.
        val three = read(base, "Die [g:Schwäne] ziehen", "Die [g:Schwäne] ziehen", "Die Schwärme ziehen")
        val open = checkNotNull(three.result())
        assertTrue(open.open)
        assertEquals("Die Schwärme ziehen", open.text())
        assertEquals(Step.OPUS, three.nextStep(three.regions[0], false, emptySet()))
        assertNull(three.nextStep(three.regions[0], true, emptySet()))

        val four =
            read(base, "Die [g:Schwäne] ziehen", "Die [g:Schwäne] ziehen", "Die Schwärme ziehen", "Die Schwärme ziehen")
        val settled = checkNotNull(four.result())
        assertFalse(settled.open)
        assertEquals(listOf("Schwärme"), settled.listed())
    }

    @Test
    fun `dropped words are escalated`() {
        val base = page(line("Ohne ein Stativ geht es nicht", 0.1, confidence = 0.3f))

        listOf("Ohne ein stabiles Stativ geht es nicht" to "Ohne ein Stativ geht es nicht").forEach { (full, short) ->
            val result = checkNotNull(read(base, full, short).result())

            assertTrue(result.open)
            assertEquals(full, result.text())
            assertEquals(listOf("stabiles"), result.listed())
        }
    }

    @Test
    fun `a confident recognised word that both readings change or lack is open`() {
        val base = page(line("wir bleiben heute hier", 0.1))

        val changed = checkNotNull(read(base, "wir bleiben morgen hier", "wir bleiben morgen hier").result())
        val lacking = checkNotNull(read(base, "wir bleiben hier", "wir bleiben hier").result())

        assertTrue(changed.open)
        assertEquals("wir bleiben morgen hier", changed.text())
        assertTrue(lacking.open)
        assertEquals("wir bleiben heute hier", lacking.text())
    }

    @Test
    fun `numbers and camera models in glare are escalated although both runs agree`() {
        val base = page(line("mit der Panasonic G9 bei 500 mm", 0.1))
        val text = "mit der Panasonic G9 bei 500 mm"

        assertFalse(checkNotNull(read(base, text, text).result()).open)
        val glared = checkNotNull(read(base, text, text, glare = EVERYWHERE).result())

        assertTrue(glared.open)
        // Confirmed by the recognition, a noun is no risk; a camera model and a number are.
        assertTrue(
            checkNotNull(
                read(base, text, text, "mit der Panasonic G9 bei 500 mm", glare = EVERYWHERE).result(),
            ).let {
                !it.open
            },
        )
        assertEquals(text.split(" "), glared.listed())
    }

    @Test
    fun `an illegible mark never enters the text`() {
        val base = page(line("der alte Baum", 0.1, confidence = 0.3f))

        val result = checkNotNull(read(base, "der [?] Baum", "der [?] Baum", "der [?] Baum").result())

        assertTrue(result.open)
        assertEquals("der alte Baum", result.text())
        val nothing = checkNotNull(read(page(line("x", 0.1)), "x [?]", "x [?]").result())
        assertEquals("x", nothing.text())
        assertEquals(1, nothing.illegible.size)
    }

    @Test
    fun `chatter at the edges is dropped and listed`() {
        val base = page(line("Der Kranich ruft", 0.1, confidence = 0.3f))
        val chatter = "Here is the text:\nDer Kranich ruft"

        val result = checkNotNull(read(base, chatter, chatter).result())

        assertEquals("Der Kranich ruft", result.text())
        assertEquals(listOf("Here", "is", "the", "text:"), result.unplaced)
    }

    @Test
    fun `a split word of the recognition is not doubled`() {
        val base = page(line("der Baum stamm fiel", 0.1, confidence = 0.3f))

        val result = checkNotNull(read(base, "der Baumstamm fiel", "der Baumstamm fiel").result())

        assertEquals("der Baumstamm fiel", result.text())
    }

    @Test
    fun `model words take the boxes of the recognition and others stand between them`() {
        val base = page(line("Die Vögel hier", 0.1, confidence = 0.3f))

        val result = checkNotNull(read(base, "Die großen Vögel hier", "Die großen Vögel hier").result())

        val boxes = result.words.map { it.word.box }
        assertEquals(base.lines[0].words[1].box, boxes[2])
        assertTrue(boxes.all { it.right > it.left && it.top == 0.1 })
        assertTrue(boxes.zipWithNext().all { (a, b) -> a.left < b.left && a.right <= b.left + 1e-9 })
    }

    @Test
    fun `without recognised words the lines of the answer share the area`() {
        val area = Box(0.2, 0.4, 0.8, 0.6)
        val region = Region(emptyList(), listOf(area))
        val answers = listOf(Step.FIRST, Step.SECOND).map { Answer(it, "m", "nur hier\nzu lesen", "stop") }
        val model = ModelPage("key", PageText(), listOf(area), listOf(RegionReading(region, answers)), true)

        val corrected = model.corrected()

        assertEquals(
            listOf("nur hier", "zu lesen"),
            corrected.text.lines.map { l -> l.words.joinToString(" ") { it.text } },
        )
        assertEquals(
            0.5,
            corrected.text.lines[1]
                .words[0]
                .box.top,
            1e-9,
        )
        assertEquals(2, corrected.uncertain.size)
    }

    @Test
    fun `an unusable answer keeps the recognition and the area is listed`() {
        val base = page(line("eins zwei drei vier fünf sechs", 0.1, confidence = 0.3f))
        val short = read(base, "eins", "eins")

        assertNull(short.result())
        assertEquals(base, short.corrected().text)
        assertEquals(1, short.corrected().notRead.size)
        assertEquals(
            "eins zwei drei vier fünf sechs".split(" "),
            short
                .corrected()
                .uncertain
                .single()
                .words,
        )
        assertNull(short.nextStep(short.regions[0], false, emptySet()))
    }

    @Test
    fun `words outside the areas stay as they were`() {
        val base = page(line("oben bleibt", 0.1), line("unten dunkel", 0.5, block = 1, confidence = 0.3f))
        val region = Region(listOf(1), listOf(Box(0.1, 0.5, 0.9, 0.52)))
        val answers = listOf(Step.FIRST, Step.SECOND).map { Answer(it, "m", "unten hell", "stop") }

        val corrected = ModelPage("key", base, emptyList(), listOf(RegionReading(region, answers))).corrected()

        assertEquals(base.lines[0], corrected.text.lines[0])
        assertEquals(
            "hell",
            corrected.text.lines[1]
                .words[1]
                .text,
        )
    }
}
