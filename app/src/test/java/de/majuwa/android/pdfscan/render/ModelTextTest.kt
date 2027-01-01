package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.DraftStore
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.modelPage
import de.majuwa.android.pdfscan.draft.renderKey
import de.majuwa.android.pdfscan.draft.storeModelPage
import de.majuwa.android.pdfscan.draft.storeReading
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.Answer
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.llm.Step
import de.majuwa.android.pdfscan.llm.line
import de.majuwa.android.pdfscan.llm.page
import de.majuwa.android.pdfscan.text.GLARE_VERSION
import de.majuwa.android.pdfscan.text.GlareAreas
import de.majuwa.android.pdfscan.text.OCR_VERSION
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageReport
import de.majuwa.android.pdfscan.text.Recognition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private val BASE = page(line("Die Vogel ziehen", 0.1, confidence = 0.3f))
private val A4 = PageFormat.A4

class ModelTextTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "scan") }

    private fun session(): ScanSession {
        val session =
            ScanSession(
                DraftStore(folder.apply { mkdirs() }),
                { true },
                lane = Dispatchers.Unconfined,
                newName = { "p" },
            )
        runBlocking { session.load() }
        return session
    }

    private fun ScanSession.withPage(): Page =
        runBlocking {
            import(listOf({ "photo".byteInputStream() }))
            checkNotNull(draft()).pages.single()
        }

    private fun reading(page: Page) =
        PageReading(page.renderKey(A4), Recognition(OCR_VERSION, BASE), GlareAreas(GLARE_VERSION, emptyList()))

    private fun planned(session: ScanSession): ModelPage =
        runBlocking {
            val builder =
                ReportBuilder({ page, _ -> reading(page) }, { page, _ -> reading(page) }, session::storeReading)
            checkNotNull(SessionPages(session, PageRenderer(), builder).plan("p"))
        }

    private fun ModelPage.read(text: String) =
        copy(
            started = true,
            regions =
                regions.map { region ->
                    listOf(Step.FIRST, Step.SECOND).fold(region) { read, step ->
                        read.with(Answer(step, "m", text, "stop"))
                    }
                },
        )

    @Test
    fun `a plan is made once and stored`() {
        val session = session()
        session.withPage()

        val plan = planned(session)

        assertEquals(listOf(listOf(0)), plan.regions.map { it.region.lines })
        assertEquals(plan, planned(session))
        assertEquals(listOf("draft.json", "model-p.json", "p"), folder.list().orEmpty().sorted())
    }

    @Test
    fun `the export takes the text of the model once something was asked, also after a restart`() {
        val session = session()
        val page = session.withPage()
        val plan = planned(session)
        runBlocking {
            session.storeReading(page.id, reading(page))
            assertNull(session.correctedPage(page, A4))
            assertEquals(BASE, session.exportText(page, A4))

            session.storeModelPage(page.id, plan.read("Die Vögel ziehen"))

            val restarted = session()
            assertEquals(
                "Vögel",
                restarted
                    .exportText(page, A4)
                    ?.lines
                    ?.single()
                    ?.words
                    ?.get(1)
                    ?.text,
            )
            assertEquals(restarted.correctedPage(page, A4)?.uncertain, restarted.report(page).lines)
        }
    }

    private suspend fun ScanSession.report(page: Page) =
        PageReport.of(page.id, 1, reading(page), correctedPage(page, A4))

    @Test
    fun `a model page of another rendering is neither stored nor used, and goes with its page`() {
        val session = session()
        val page = session.withPage()
        val plan = planned(session).read("Die Vögel ziehen")
        runBlocking {
            session.storeModelPage(page.id, plan)
            session.edit { it.update(page.id) { old -> old.copy(quarterTurns = 1) } }
            val turned = page.copy(quarterTurns = 1)

            assertNull(session.modelPage(turned, A4))
            assertEquals(false, session.storeModelPage(page.id, plan))
            session.delete(page.id)
            assertEquals(false, session.storeModelPage(page.id, plan))
        }

        assertEquals(listOf("draft.json"), folder.list().orEmpty().sorted())
    }

    @Test
    fun `no pictures are cut for a plan of another rendering`() {
        val session = session()
        val page = session.withPage()
        val plan = planned(session)
        val builder = ReportBuilder({ p, _ -> reading(p) }, { p, _ -> reading(p) }, session::storeReading)
        val pages = SessionPages(session, PageRenderer(), builder)
        runBlocking {
            assertEquals(true, pages.isCurrent(page.id, plan.renderKey))
            session.edit { it.update(page.id) { old -> old.copy(quarterTurns = 1) } }

            assertEquals(false, pages.isCurrent(page.id, plan.renderKey))
            assertNull(pages.crops(page.id, plan.renderKey, plan.regions.map { it.region }))
        }
    }
}
