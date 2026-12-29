package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.Checked
import de.majuwa.android.pdfscan.text.FILL_VERSION
import de.majuwa.android.pdfscan.text.FillAreas
import de.majuwa.android.pdfscan.text.GLARE_VERSION
import de.majuwa.android.pdfscan.text.GlareAreas
import de.majuwa.android.pdfscan.text.OCR_VERSION
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.Position
import de.majuwa.android.pdfscan.text.Recognition
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

private fun complete(key: String) =
    PageReading(key, Recognition(OCR_VERSION, PageText()), GlareAreas(GLARE_VERSION, emptyList()))

class ReportBuilderTest {
    private val draft = Draft(listOf(Page("a"), Page("b"), Page("c")))
    private val read = mutableListOf<String>()
    private val stored = mutableListOf<String>()
    private val filling = Draft(listOf(Page("a", fillBackground = true)))

    private fun builder(
        known: Map<String, PageReading> = emptyMap(),
        reading: (Page) -> PageReading = { complete(it.id) },
        store: (String) -> Unit = { stored += it },
    ) = ReportBuilder(
        stored = { page, _ -> known[page.id] },
        read = { page, _ ->
            read += page.id
            reading(page)
        },
        store = { id, _ -> store(id) },
    )

    @Test
    fun `only pages without a current reading are read`() {
        val progress = mutableListOf<Pair<Int, Int>>()
        val partial = complete("b").copy(recognition = null)

        val pages =
            runBlocking {
                builder(mapOf("a" to complete("a"), "b" to partial)).build(draft) { page, count ->
                    progress += page to count
                }
            }

        assertEquals(listOf("b", "c"), read)
        assertEquals(listOf("b", "c"), stored)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertEquals(listOf(1, 2, 3), pages.map { it.number })
    }

    @Test
    fun `a page that cannot be read is listed and the others are checked`() {
        val builder =
            builder(
                reading = {
                    when (it.id) {
                        "a" -> throw OcrException("busy")
                        "b" -> throw RenderBusyException()
                        else -> complete(it.id)
                    }
                },
            )

        val pages = runBlocking { builder.build(draft) { _, _ -> } }

        assertEquals(listOf(Checked.NOTHING, Checked.NOTHING, Checked.ALL), pages.map { it.checked })
    }

    @Test
    fun `a failed re-read keeps the text that is still good`() {
        val word = Word("kept", Box(0.1, 0.1, 0.2, 0.2), 0.1f)
        val text = Recognition(OCR_VERSION, PageText(listOf(TextLine(listOf(word)))))
        val old = PageReading("a", text, GlareAreas(0, emptyList()))
        val kept = mutableListOf<PageReading>()
        val withoutText =
            ReportBuilder(
                { _, _ -> old },
                { _, _ -> complete("a").copy(recognition = null) },
                { _, made -> kept += made },
            )
        val unreadable =
            ReportBuilder({ _, _ -> old }, { _, _ -> throw IOException("gone") }, { _, made -> kept += made })
        val one = Draft(listOf(Page("a")))

        val page = runBlocking { withoutText.build(one) { _, _ -> } }.single()

        assertEquals(Checked.ALL, page.checked)
        assertEquals(text, kept.single().recognition)
        // Without a current glare part nothing can be said, and the stored reading stays as it is.
        assertEquals(Checked.NOTHING, runBlocking { unreadable.build(one) { _, _ -> } }.single().checked)
        assertEquals(1, kept.size)
    }

    @Test
    fun `a reading without areas to fill is renewed only for a page that is filled`() {
        val old = complete("a")

        runBlocking { builder(mapOf("a" to old)).build(Draft(listOf(Page("a")))) { _, _ -> } }
        assertEquals(emptyList<String>(), read)

        runBlocking { builder(mapOf("a" to old)).build(filling) { _, _ -> } }
        assertEquals(listOf("a"), read)
    }

    @Test
    fun `filled areas are listed only when the switch is on and no text is near`() {
        val near = Box(0.45, 0.45, 0.5, 0.5)
        val far = Box(0.8, 0.8, 0.85, 0.85)
        val line = TextLine(listOf(Word("near", Box(0.4, 0.46, 0.44, 0.48), 0.9f)))
        val reading =
            complete("a").copy(
                recognition = Recognition(OCR_VERSION, PageText(listOf(line))),
                fill = FillAreas(FILL_VERSION, listOf(near, far), 0.7),
            )
        val builder = builder(mapOf("a" to reading))

        val on = runBlocking { builder.build(filling) { _, _ -> } }.single()
        val off = runBlocking { builder.build(Draft(listOf(Page("a")))) { _, _ -> } }.single()

        assertEquals(listOf(Position.of(far)), on.filled)
        assertEquals(emptyList<Position>(), off.filled)
    }

    @Test
    fun `on a page without recognised words nothing is listed as filled`() {
        val reading = complete("a").copy(fill = FillAreas(FILL_VERSION, listOf(Box(0.1, 0.1, 0.2, 0.2)), 0.7))

        val page = runBlocking { builder(mapOf("a" to reading)).build(filling) { _, _ -> } }.single()

        assertEquals(emptyList<Position>(), page.filled)
    }

    @Test
    fun `a reading that cannot be stored still counts`() {
        val pages = runBlocking { builder(store = { throw IOException("full") }).build(draft) { _, _ -> } }

        assertEquals(List(3) { Checked.ALL }, pages.map { it.checked })
    }

    @Test
    fun `filled areas that cannot be determined are said to be unknown`() {
        // A stored reading from before the areas were looked for, and the page cannot be read again.
        val builder = builder(mapOf("a" to complete("a")), reading = { throw RenderBusyException() })
        val unread = builder(mapOf("a" to complete("a").copy(recognition = null)), reading = { complete(it.id) })

        val old = runBlocking { builder.build(filling) { _, _ -> } }.single()
        val without = runBlocking { unread.build(filling) { _, _ -> } }.single()
        val off = runBlocking { builder.build(Draft(listOf(Page("a")))) { _, _ -> } }.single()

        assertEquals(listOf(true, true, false), listOf(old, without, off).map { it.fillUnknown })
    }
}
