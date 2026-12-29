package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val COPYRIGHT = "I'm sorry, but I can't transcribe this copyrighted magazine text."

/** Scenarios found in review. */
class ReviewTest {
    private fun model(
        base: PageText,
        regions: List<RegionReading>,
        glare: List<Box>,
        vararg contents: String,
    ): ModelPage {
        val read =
            contents.foldIndexed(regions.first()) { i, reading, text ->
                reading.with(Answer(Step.entries[i], "m", text, "stop"))
            }
        return ModelPage("key", base, glare, listOf(read) + regions.drop(1), started = true)
    }

    /** As the app plans it: [covered] is the glare, all in one area. */
    private fun planned(
        base: PageText,
        covered: List<Box>,
        vararg contents: String,
    ): ModelPage {
        val areas = if (covered.isEmpty()) emptyList() else listOf(covered.bounds())
        return model(base, chooseRegions(base, areas, covered), covered, *contents)
    }

    private fun ModelPage.pdf() = corrected().text.lines.map { line -> line.words.joinToString(" ") { it.text } }

    private fun ModelPage.listed() = corrected().uncertain.flatMap { it.words }

    private fun assertNotRead(
        base: PageText,
        covered: List<Box>,
        reply: String,
    ) {
        val model = planned(base, covered, reply, reply)

        assertEquals(base, model.corrected().text)
        assertEquals(1, model.corrected().notRead.size)
    }

    @Test
    fun `a refusal or a no text reply never replaces the text of a page`() {
        assertNotRead(page(line("Ii lL", 0.1, confidence = 0.3f)), emptyList(), "No text is visible.")
        assertNotRead(page(line("Dre Vogcl zichcn irn Hcrbst nach", 0.1, confidence = 0.4f)), emptyList(), COPYRIGHT)
        val confident = page(line("Die Vögel ziehen im Herbst nach", 0.1))
        assertNotRead(confident, listOf(Box(0.1, 0.1, 0.9, 0.12)), COPYRIGHT)
        val long = page(line("Die Vögel ziehen im Herbst nach Süden und kommen im März", 0.1, confidence = 0.4f))
        assertNotRead(long, emptyList(), "I cannot read any text in this image.")
        // Something else without any remark: the recognised words are not in it.
        assertNotRead(long, emptyList(), "A bird sits on a branch near water.")
    }

    @Test
    fun `glare without words takes no remark into the text`() {
        val glare = listOf(Box(0.2, 0.5, 0.6, 0.6))

        listOf("No text is visible.", "There is no legible text in this crop.", "[no text]", "Illegible")
            .forEach { assertNotRead(PageText(), glare, it) }

        val words = planned(PageText(), glare, "Abflug im Herbst", "Abflug im Herbst")
        assertEquals(listOf("Abflug", "im", "Herbst"), words.listed())
    }

    @Test
    fun `a remark beside the transcription stays out and a changed doubtful word is listed`() {
        val base = page(line("Die Vogel ziehen", 0.1, confidence = 0.3f))
        val reply = "I can't read the last part of this image.\nDie Vögel ziehen"

        val model = planned(base, emptyList(), reply, reply)

        assertEquals(listOf("Die Vögel ziehen"), model.pdf())
        assertEquals(listOf("Vögel"), model.listed())
    }

    @Test
    fun `a hidden line between two recognised ones gets its own line in the glare and is listed`() {
        val base = page(line("Die Vögel ziehen", 0.1), line("wieder nach Norden", 0.16))
        val covered = listOf(Box(0.1, 0.115, 0.3, 0.125), Box(0.1, 0.125, 0.9, 0.155), Box(0.1, 0.155, 0.3, 0.165))
        val text = "Die Vögel ziehen\nmit Brennweite 50 im März\nwieder nach Norden"

        val model = planned(base, covered, text, text)

        assertEquals(text.lines(), model.pdf())
        val hidden =
            model
                .corrected()
                .text.lines[1]
                .words
        assertTrue(hidden.all { it.box.top >= 0.12 - 1e-9 && it.box.bottom <= 0.16 + 1e-9 })
        assertTrue(hidden.first().box.right - hidden.first().box.left > 0.05)
        // With the two words that stand under the glare themselves.
        assertEquals("Die mit Brennweite 50 im März wieder".split(" "), model.listed())
        // A number under glare is checked although both readings agree.
        assertEquals(Step.SONNET, model.nextStep(model.regions[0], false, emptySet()))
    }

    @Test
    fun `hidden lines before and after the recognised text are kept`() {
        val base = page(line("Die Vögel ziehen", 0.3), line("nach Süden", 0.33))
        val covered = listOf(Box(0.1, 0.2, 0.9, 0.31), Box(0.1, 0.32, 0.9, 0.45))
        val text = "Im Herbst\nDie Vögel ziehen\nnach Süden\nund kommen im März\nwieder zurück"

        val model = planned(base, covered, text, text)

        assertEquals(text.lines(), model.pdf())
        val boxes =
            model
                .corrected()
                .text.lines
                .map { it.words.first().box }
        assertTrue(boxes.zipWithNext().all { (above, below) -> above.top < below.top })
        // Everything here is under glare.
        assertEquals(text.split(" ", "\n"), model.listed())
    }

    @Test
    fun `words before and after the recognised ones on their line stay and are listed`() {
        val base = page(line("Vögel ziehen", 0.1, confidence = 0.3f))

        val model = planned(base, emptyList(), "Die Vögel ziehen fort", "Die Vögel ziehen fort")

        assertEquals(listOf("Die Vögel ziehen fort"), model.pdf())
        assertEquals(listOf("Die", "fort"), model.listed())
    }

    @Test
    fun `marks of headings and emphasis are removed`() {
        val words = parseTranscription("## **Tipps** für _schöne_ Fotos *heute*\n* Stern a_b").map { it.text }

        assertEquals(listOf("Tipps", "für", "schöne", "Fotos", "heute", "*", "Stern", "a_b"), words)
    }

    @Test
    fun `a truncated answer is asked for once more with a higher limit`() {
        val base = page(line("Die Vögel", 0.1, confidence = 0.3f))
        val region = chooseRegions(base, emptyList(), emptyList()).single()
        val cut = Answer(Step.FIRST, "m", "", "length")
        val once = ModelPage("k", base, emptyList(), listOf(region.with(cut)))
        val twice = once.copy(regions = listOf(region.with(cut).with(cut)))

        assertEquals(Step.FIRST, once.nextStep(once.regions[0], false, emptySet()))
        assertNull(twice.nextStep(twice.regions[0], false, emptySet()))
        assertEquals(2 * maxTokens(Step.FIRST, 40), maxTokens(Step.FIRST, 40, retry = true))
        // Two recognised words say little about a large area under glare.
        assertEquals(400, expectedWords(base, Region(listOf(0), listOf(Box(0.0, 0.0, 1.0, 0.4)))))
    }

    @Test
    fun `a truncated answer of a stronger model is retried before the next one`() {
        val base = page(line("Die Vögel", 0.1, confidence = 0.3f))
        val region = chooseRegions(base, emptyList(), emptyList()).single()
        val doubt = listOf(Step.FIRST, Step.SECOND).map { Answer(it, "m", "Die [g:Vögel]", "stop") }
        val cut = Answer(Step.SONNET, "m", "", "length")

        fun next(vararg answers: Answer): Step? {
            val model = ModelPage("k", base, emptyList(), listOf(region.copy(answers = doubt + answers)))
            return model.nextStep(model.regions[0], false, emptySet())
        }

        assertEquals(Step.SONNET, next(cut))
        assertEquals(Step.OPUS, next(cut, cut))
    }

    @Test
    fun `text that sounds like a remark is text`() {
        val base =
            page(
                line("I can't believe how many birds", 0.1, confidence = 0.5f),
                line("There is no better lens", 0.13, confidence = 0.5f),
            )
        val text = "Here is the transcription:\nI can't believe how many birds\nThere is no better lens"

        assertEquals(text.lines().drop(1), planned(base, emptyList(), text, text).pdf())

        val hidden = "There is no better lens\nI can't believe it"
        val glare = listOf(Box(0.2, 0.5, 0.6, 0.6))
        assertEquals(hidden.lines(), planned(PageText(), glare, hidden, hidden).pdf())
        assertNotRead(PageText(), glare, "I'm sorry, but I can't help with that.")
    }

    @Test
    fun `words beside a badly recognised last line stay`() {
        val base = page(line("Der Kranich ruft", 0.1, confidence = 0.3f), line("~|", 0.13, confidence = 0.1f))
        val text = "Der Kranich ruft\nam Abend laut"

        assertEquals(text.lines(), planned(base, emptyList(), text, text).pdf())
    }

    @Test
    fun `a word that one reading splits is not doubled`() {
        val base = page(line("der Vogelzug beginnt", 0.1, confidence = 0.3f))

        listOf("der Vogelzug beginnt" to "der Vogel zug beginnt", "der Vogel zug beginnt" to "der Vogelzug beginnt")
            .forEach { (first, second) ->
                val model = planned(base, emptyList(), first, second)

                assertEquals(listOf("der Vogelzug beginnt"), model.pdf())
            }
    }

    @Test
    fun `an error without an error object is not asked for again and again`() {
        val pages = Pages()
        val transport = FakeTransport { Result.success(HttpResponse(200, completion("Die", "error", 0.1))) }

        val outcome = run(pages, transport, listOf("a"))

        assertEquals(1, transport.requests.size)
        assertEquals(0.1, outcome.cost, 0.0)
        assertEquals(
            FAILED_ANSWER,
            pages.stored
                .getValue("a")
                .regions[0]
                .answers
                .single()
                .finishReason,
        )
    }

    @Test
    fun `a step of an area is requested at most twice`() {
        val transport = FakeTransport { Result.success(HttpResponse(200, completion("", "length"))) }

        run(Pages(), transport, listOf("a"))

        assertEquals(2, transport.requests.size)
    }

    private class Pages : ReadingPages {
        val versions = mutableMapOf("a" to 1, "b" to 1)
        val stored = mutableMapOf<String, ModelPage>()

        private fun key(id: String) = "$id${versions[id]}"

        override suspend fun plan(id: String): ModelPage =
            stored[id]?.takeIf { it.renderKey == key(id) } ?: run {
                val text = page(line("Die Vogcl ziehen", 0.1, confidence = 0.3f))
                ModelPage(key(id), text, emptyList(), chooseRegions(text, emptyList(), emptyList()))
                    .also { stored[id] = it }
            }

        override suspend fun isCurrent(
            id: String,
            renderKey: String,
        ) = key(id) == renderKey

        override suspend fun crops(
            id: String,
            renderKey: String,
            regions: List<Region>,
        ) = regions.map { RegionCrops(emptyList(), emptyList()) }.takeIf { key(id) == renderKey }

        override suspend fun save(
            id: String,
            page: ModelPage,
        ): Boolean {
            if (page.renderKey != key(id)) return false
            stored[id] = page
            return true
        }
    }

    private fun run(
        pages: Pages,
        transport: FakeTransport,
        ids: List<String> = listOf("a", "b"),
    ): RunOutcome =
        runBlocking {
            val job = ReadingJob(pages, OpenRouter(transport) {})
            val pending = job.pending(ids, false)
            job.run(pending, RunSettings("k", false, "h", "s", "o")) { _, _ -> }
        }

    @Test
    fun `a page edited during a run is not uploaded and its areas are left`() {
        val pages = Pages()
        var calls = 0
        val transport =
            FakeTransport {
                if (++calls == 1) pages.versions["b"] = 2
                Result.success(ok("Die Vögel ziehen"))
            }

        val outcome = run(pages, transport)

        assertEquals(2, transport.requests.size)
        assertEquals(1, outcome.areasRead)
        assertEquals(1, outcome.areasLeft)
    }

    @Test
    fun `an edit of the page in work stops its requests`() {
        val pages = Pages()
        val transport =
            FakeTransport {
                pages.versions["a"] = 2
                Result.success(HttpResponse(429, ""))
            }

        run(pages, transport, listOf("a"))

        // Not even the retry is sent.
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `stored answers count although the run did not mark the page`() {
        val pages = Pages()
        val page = runBlocking { pages.plan("a") }
        assertFalse(page.counts)

        val answered = page.copy(regions = listOf(page.regions[0].with(Answer(Step.FIRST, "m", "x", "stop"))))

        assertTrue(answered.counts)
    }

    @Test
    fun `content that moderation refuses costs its area only`() {
        val flagged = """{"error":{"code":403,"metadata":{"reasons":["x"],"flagged_input":"y"}}}"""
        var calls = 0
        val transport =
            FakeTransport { Result.success(if (++calls == 1) HttpResponse(403, flagged) else ok("Die Vögel ziehen")) }

        val outcome = run(Pages(), transport)

        assertNull(outcome.stopped)
        assertEquals(1, outcome.areasRead)
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun `an error inside a successful response keeps its cost and is asked again`() {
        val failed =
            """{"error":{"code":502},"usage":{"cost":0.25},"choices":[{"message":{"content":"Die"}}]}"""
        val pages = Pages()

        val outcome = run(pages, FakeTransport { Result.success(HttpResponse(200, failed)) }, listOf("a"))

        assertEquals(0.25, outcome.cost, 0.0)
        val answer =
            pages.stored
                .getValue("a")
                .regions[0]
                .answers
                .single()
        assertEquals("Die" to FAILED_ANSWER, answer.content to answer.finishReason)
        val again = FakeTransport { Result.success(ok("Die Vögel ziehen")) }
        assertEquals(1, run(pages, again, listOf("a")).areasRead)
        assertEquals(2, again.requests.size)
    }
}
