package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.llm.Answer
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.llm.Region
import de.majuwa.android.pdfscan.llm.RegionReading
import de.majuwa.android.pdfscan.llm.Step
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.Recognition
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReadingStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "scan").apply { mkdirs() } }

    private fun session(): ScanSession {
        var names = 0
        val session =
            ScanSession(DraftStore(folder), { true }, lane = Dispatchers.Unconfined, newName = { "p${++names}" })
        runBlocking { session.load() }
        return session
    }

    private fun ScanSession.withPage(): Page =
        runBlocking {
            import(listOf({ "photo".byteInputStream() }))
            checkNotNull(draft()).pages.last()
        }

    private fun reading(page: Page) = PageReading(page.renderKey(PageFormat.A4), Recognition(1, PageText()))

    private fun ScanSession.stored(page: Page) = runBlocking { reading(page, PageFormat.A4) }

    private fun files(): List<String> = folder.list().orEmpty().sorted()

    @Test
    fun `a reading is kept over a restart`() {
        val session = session()
        val page = session.withPage()
        runBlocking { session.storeReading(page.id, reading(page)) }

        assertEquals(reading(page), session().stored(page))
        assertEquals(listOf("draft.json", "p1", "reading-p1.json"), files())
    }

    @Test
    fun `everything that changes the picture changes the key`() {
        val page = Page("a")
        val key = page.renderKey(PageFormat.A4)
        val bent = Quad.DEFAULT.copy(topLeft = Point(0.1, 0.1))

        assertNotEquals(key, page.copy(outline = bent).renderKey(PageFormat.A4))
        assertNotEquals(key, page.copy(quarterTurns = 1).renderKey(PageFormat.A4))
        assertNotEquals(key, page.copy(correction = false).renderKey(PageFormat.A4))
        assertNotEquals(key, page.copy(reduceGlare = true).renderKey(PageFormat.A4))
        assertNotEquals(key, page.renderKey(PageFormat.A5))
    }

    @Test
    fun `the fill switch changes no key, so readings and answers stay`() {
        val page = Page("a")

        assertEquals(page.renderKey(PageFormat.A4), page.copy(fillBackground = true).renderKey(PageFormat.A4))
    }

    @Test
    fun `a stored reading from before the areas to fill loads without them`() {
        val session = session()
        val page = session.withPage()
        runBlocking { session.storeReading(page.id, reading(page)) }
        val stored = File(folder, "reading-p1.json")
        stored.writeText(stored.readText().replace(",\"fill\":null", ""))

        assertNull(session().stored(page)?.currentFill)
        assertEquals(PageText(), session().stored(page)?.currentText)
    }

    @Test
    fun `a reading of another rendering is neither stored nor returned`() {
        val session = session()
        val page = session.withPage()
        runBlocking {
            session.storeReading(page.id, reading(page))
            session.edit { it.update(page.id) { old -> old.copy(quarterTurns = 1) } }
        }
        val turned = page.copy(quarterTurns = 1)

        assertNull(session.stored(turned))
        runBlocking { session.storeReading(page.id, reading(page)) }
        assertNull(session.stored(turned))
    }

    @Test
    fun `a damaged reading is ignored and the scan loads`() {
        val session = session()
        val page = session.withPage()
        File(folder, "reading-${page.id}.json").writeText("{ broken")

        val restarted = session()

        assertNull(restarted.stored(page))
        assertEquals(listOf(page), runBlocking { restarted.draft()?.pages })
    }

    @Test
    fun `page and reading are deleted together, also while the page is read`() {
        val session = session()
        val page = session.withPage()
        runBlocking {
            session.storeReading(page.id, reading(page))
            session.delete(page.id)
            // The reading that was running while the page was deleted.
            session.storeReading(page.id, reading(page))
        }

        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun `a new scan removes readings, also one that ends afterwards`() {
        val session = session()
        val page = session.withPage()
        runBlocking {
            session.storeReading(page.id, reading(page))
            session.deleteAll(File(temporary.root, "trash"))
            session.storeReading(page.id, reading(page))
        }

        assertFalse(folder.exists())
    }

    @Test
    fun `loading removes readings without a page and unfinished ones`() {
        val page = session().withPage()
        File(folder, "reading-gone.json").writeText("{}")
        File(folder, "reading-123.tmp").writeText("part")

        session()

        assertEquals(listOf("draft.json", page.photo), files())
    }

    private fun model(
        page: Page,
        answered: Boolean,
        content: String = "",
    ): ModelPage {
        val word = Word("Karte", Box(0.1, 0.1, 0.3, 0.12), 0.9f)
        val region = Region(listOf(0), listOf(word.box))
        val answers =
            if (answered) listOf(Answer(Step.FIRST, "model", content, "stop")) else emptyList()
        return ModelPage(
            page.renderKey(PageFormat.A4),
            PageText(listOf(TextLine(listOf(word)))),
            emptyList(),
            listOf(RegionReading(region, answers)),
            started = answered,
        )
    }

    private fun ScanSession.read(page: Page) = runBlocking { modelPage(page, PageFormat.A4) }

    @Test
    fun `paid answers survive a new rendering and count again when the page is as it was`() {
        val session = session()
        val page = session.withPage()
        val paid = model(page, answered = true)
        runBlocking { session.storeModelPage(page.id, paid) }
        val changed = page.copy(quarterTurns = 1)
        runBlocking { session.edit { it.update(page.id) { changed } } }

        runBlocking { session.storeModelPage(page.id, model(changed, answered = false)) }
        runBlocking { session.edit { it.update(page.id) { page } } }

        assertEquals(paid, session().read(page))
        runBlocking { session.delete(page.id) }
        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun `an approval is withdrawn when models no longer doubt a word`() {
        val session = session()
        val page = session.withPage().retype(true, PageFormat.A4)
        runBlocking { session.edit { it.update(page.id) { page } } }

        fun approved() =
            runBlocking { session.draft() }
                ?.pages
                ?.single()
                ?.activeRebuild(PageFormat.A4)

        // Glare lies on the word, so it is in doubt.
        val doubted = model(page, answered = true).copy(glare = listOf(Box(0.0, 0.0, 1.0, 1.0)), regions = emptyList())
        runBlocking { session.storeModelPage(page.id, doubted) }
        assertNotNull(approved())
        // The same rendering, read without the doubt.
        runBlocking { session.storeModelPage(page.id, doubted.copy(glare = emptyList())) }

        assertNull(approved())
    }
}
