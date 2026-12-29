package de.majuwa.android.pdfscan.text

import de.majuwa.android.pdfscan.llm.Corrected
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private object Words : ReportWords {
    override val retyped = "retyped"
    override val fillUnknown = "fill unknown"
    override val title = "Report"
    override val note = "Missing words are not listed."
    override val nothingFound = "Nothing"
    override val textUnread = "No text"
    override val glareUnjudged = "Not judged"
    override val pageUnread = "Not checked"
    override val shortened = "..."

    override fun page(number: Int) = "Page $number"

    override fun area(position: Position) = "Glare ${position.vertical} ${position.horizontal}"

    override fun line(line: UncertainLine) = "${line.words} in ${line.line}"

    override fun notRead(position: Position) = "Not read ${position.vertical}"

    override fun illegible(position: Position) = "Illegible ${position.vertical}"

    override fun unplaced(words: List<String>) = "Unplaced $words"

    override fun filled(position: Position) = "Filled ${position.vertical}"
}

private val GLARE = Box(0.7, 0.7, 0.95, 0.95)

private fun word(
    text: String,
    left: Double,
    top: Double,
    confidence: Float = 0.9f,
) = Word(text, Box(left, top, left + 0.1, top + 0.02), confidence)

private fun reading(
    text: PageText?,
    glare: List<Box> = listOf(GLARE),
) = PageReading("key", text?.let { Recognition(OCR_VERSION, it) }, GlareAreas(GLARE_VERSION, glare))

class ReportTest {
    @Test
    fun `a word under glare or of low confidence is uncertain`() {
        assertTrue(word("a", 0.75, 0.8).isUncertain(listOf(GLARE)))
        assertTrue(word("a", 0.1, 0.1, 0.3f).isUncertain(emptyList()))
        assertEquals(false, word("a", 0.1, 0.1).isUncertain(listOf(GLARE)))
    }

    @Test
    fun `uncertain words are listed with their line and areas with their position`() {
        val text =
            PageText(
                listOf(
                    TextLine(listOf(word("clear", 0.1, 0.1), word("line", 0.3, 0.1))),
                    TextLine(listOf(word("under", 0.5, 0.8), word("glare", 0.8, 0.8))),
                ),
            )

        val page = PageReport.of("id", 2, reading(text))

        assertEquals(Checked.ALL, page.checked)
        assertEquals(listOf(Position(Vertical.BOTTOM, Horizontal.RIGHT)), page.areas)
        assertEquals(listOf(UncertainLine("under glare", listOf("glare"))), page.lines)
    }

    @Test
    fun `a word in the box around an area but not in the area is certain`() {
        val glare = GlareAreas(GLARE_VERSION, listOf(Box(0.0, 0.0, 1.0, 1.0)), listOf(Box(0.0, 0.0, 0.2, 1.0)))
        val text = PageText(listOf(TextLine(listOf(word("under", 0.1, 0.5), word("beside", 0.5, 0.5)))))

        val page = PageReport.of("id", 1, PageReading("key", Recognition(OCR_VERSION, text), glare))

        assertEquals(listOf("under"), page.lines.single().words)
        assertEquals(listOf(Position(Vertical.MIDDLE, Horizontal.CENTRE)), page.areas)
    }

    @Test
    fun `a page on which glare cannot be judged says so`() {
        val glare = GlareAreas(GLARE_VERSION, emptyList(), judged = false)
        val page = PageReport.of("id", 1, PageReading("key", Recognition(OCR_VERSION, PageText()), glare))

        assertEquals(listOf("Not judged"), page.sentences(Words))
    }

    @Test
    fun `positions are thirds of the page`() {
        assertEquals(Position(Vertical.TOP, Horizontal.LEFT), Position.of(Box(0.0, 0.0, 0.2, 0.2)))
        assertEquals(Position(Vertical.MIDDLE, Horizontal.CENTRE), Position.of(Box(0.0, 0.0, 1.0, 1.0)))
        assertEquals(Position(Vertical.BOTTOM, Horizontal.RIGHT), Position.of(Box(1.0, 1.0, 1.0, 1.0)))
    }

    @Test
    fun `parts of another version do not count`() {
        val old = PageReading("key", Recognition(0, PageText()), GlareAreas(0, listOf(GLARE)))

        assertEquals(Checked.NOTHING, PageReport.of("id", 1, old).checked)
        assertEquals(Checked.NOTHING, PageReport.of("id", 1, null).checked)
        assertEquals(Checked.GLARE_ONLY, PageReport.of("id", 1, reading(null)).checked)
    }

    @Test
    fun `the shared text lists every page`() {
        val pages =
            listOf(
                PageReport.of("a", 1, reading(PageText(), emptyList())),
                PageReport.of("b", 2, reading(null)),
                PageReport.of("c", 3, null),
            )

        assertEquals(
            "Report\nMissing words are not listed.\n\nPage 1\nNothing\n\n" +
                "Page 2\nNo text\nGlare BOTTOM RIGHT\n\nPage 3\nNot checked\n",
            reportText(pages, Words),
        )
    }

    @Test
    fun `a very long report is cut and says so`() {
        val pages = List(100) { PageReport("$it", it + 1, Checked.NOTHING) }

        val text = reportText(pages, Words, limit = 200)

        assertTrue(text.length < 220)
        assertTrue(text.endsWith("...\n"))
    }

    @Test
    fun `after a model the report lists what it read, missed and could not place`() {
        val model =
            Corrected(
                text = PageText(),
                uncertain = listOf(UncertainLine("die Vögel", listOf("Vögel"))),
                notRead = listOf(Box(0.0, 0.0, 0.2, 0.1), Box(0.0, 0.05, 0.3, 0.2)),
                unplaced = listOf("Hier"),
                illegible = listOf(Box(0.4, 0.8, 0.5, 0.9)),
            )

        val report = PageReport.of("a", 1, reading(PageText(), emptyList()), model)

        assertEquals(
            listOf("[Vögel] in die Vögel", "Not read TOP", "Illegible BOTTOM", "Unplaced [Hier]"),
            report.sentences(Words),
        )
    }
}

class RetypedReportTest {
    @Test
    fun `a filled area is listed beside its glare area`() {
        val report = PageReport.of("id", 1, reading(PageText(), listOf(GLARE)))
        val filled = report.copy(filled = listOf(Position.of(GLARE)))

        assertEquals(listOf("Glare BOTTOM RIGHT", "Filled BOTTOM"), filled.sentences(Words))
    }

    @Test
    fun `a retyped page is named also without uncertain words and when it could not be read`() {
        val glare = GlareAreas(GLARE_VERSION, emptyList())
        val clean = PageReport.of("id", 1, PageReading("key", Recognition(OCR_VERSION, PageText()), glare))
        val unread = PageReport.of("id", 1, null)

        assertEquals(listOf("retyped", Words.nothingFound), clean.copy(retyped = true).sentences(Words))
        assertEquals(listOf(Words.pageUnread, "retyped"), unread.copy(retyped = true).sentences(Words))
        assertEquals(listOf(Words.nothingFound), clean.sentences(Words))
    }
}
