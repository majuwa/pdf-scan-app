package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.Face
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetLine
import de.majuwa.android.pdfscan.text.SetPage
import de.majuwa.android.pdfscan.text.SetWord
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

private class FakeTarget(
    private var empty: Boolean = true,
    private val stream: () -> OutputStream? = { null },
) : ExportTarget {
    val written = ByteArrayOutputStream()
    var opened = false
    var deleted = false

    override fun isEmpty(): Boolean = empty

    override fun open(): OutputStream {
        opened = true
        empty = true
        return stream() ?: written
    }

    override fun delete() {
        deleted = true
    }
}

class PdfExporterTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val draft = Draft(pages = listOf(Page("a"), Page("b"), Page("c")))
    private val rendered = mutableListOf<String>()

    private fun exporter(
        jpegSize: Int = 3,
        text: PageText = PageText(),
        render: suspend (Page) -> Unit = {},
    ) = PdfExporter(temporary.root, { page, format, withText ->
        render(page)
        rendered += page.photo
        val read = if (withText) text else PageText()
        EncodedPage(ByteArray(jpegSize), 10, 14, format.shortMm, format.longMm, read)
    })

    private fun cached(): List<String> =
        temporary.root
            .list()
            .orEmpty()
            .toList()

    @Test
    fun `all pages are written in order and the cache file is removed`() {
        val target = FakeTarget()
        val progress = mutableListOf<Pair<Int, Int>>()

        runBlocking { exporter().export(draft, target) { page, count -> progress += page to count } }

        val pdf = target.written.toString(Charsets.ISO_8859_1.name())
        assertEquals(listOf("a", "b", "c"), rendered)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertTrue(pdf.contains("/Count 3"))
        assertTrue(pdf.endsWith("%%EOF\n"))
        assertFalse(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `cancelling while rendering removes the empty target and the cache file`() {
        val target = FakeTarget()

        runBlocking {
            val export = launch { exporter { awaitCancellation() }.export(draft, target) { _, _ -> } }
            while (cached().isEmpty()) yield()
            export.cancelAndJoin()
        }

        assertFalse(target.opened)
        assertTrue(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `cancelling while copying removes the unfinished file`() {
        lateinit var cancel: () -> Unit
        val target =
            FakeTarget {
                object : OutputStream() {
                    override fun write(b: Int) = cancel()
                }
            }

        runBlocking {
            val export = launch { exporter(jpegSize = 3 * DEFAULT_BUFFER_SIZE).export(draft, target) { _, _ -> } }
            cancel = { export.cancel() }
            export.join()
            assertTrue(export.isCancelled)
        }

        assertTrue(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `a cancel that arrives when the file is complete does not undo the export`() {
        lateinit var cancel: () -> Unit
        val written = ByteArrayOutputStream()
        val target =
            FakeTarget {
                object : OutputStream() {
                    override fun write(b: Int) = written.write(b)

                    override fun close() = cancel()
                }
            }
        var finished = false

        runBlocking {
            val export =
                launch {
                    exporter().export(draft, target) { _, _ -> }
                    finished = true
                }
            cancel = { export.cancel() }
            export.join()
        }

        assertTrue(finished)
        assertTrue(written.toString(Charsets.ISO_8859_1.name()).endsWith("%%EOF\n"))
        assertFalse(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `a write error is reported and the unfinished file removed`() {
        val target =
            FakeTarget {
                object : OutputStream() {
                    override fun write(b: Int): Unit = throw IOException("No space left")
                }
            }

        assertThrows(IOException::class.java) {
            runBlocking { exporter().export(draft, target) { _, _ -> } }
        }

        assertTrue(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `a render error keeps a file that was there before`() {
        val target = FakeTarget(empty = false)

        assertThrows(IOException::class.java) {
            runBlocking { exporter { throw IOException("unreadable") }.export(draft, target) { _, _ -> } }
        }

        assertFalse(target.opened)
        assertFalse(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    private val words = PageText(listOf(TextLine(listOf(Word("Hi", Box(0.1, 0.1, 0.2, 0.2), 1f)))))

    private fun export(
        exporter: PdfExporter,
        withText: Boolean = true,
    ): String {
        val target = FakeTarget()
        runBlocking { exporter.export(draft, target, withText) { _, _ -> } }
        return target.written.toString(Charsets.ISO_8859_1.name())
    }

    @Test
    fun `the words of the pages get into the file`() {
        val pdf = export(exporter(text = words))

        assertEquals(3, Regex("<00480069> Tj").findAll(pdf).count())
    }

    @Test
    fun `a page without words is exported without a text layer`() {
        val pdf = export(exporter(text = PageText()))

        assertTrue(pdf.contains("/Count 3"))
        assertFalse(pdf.contains("/Font"))
    }

    @Test
    fun `an export without text has none`() {
        val pdf = export(exporter(text = words), withText = false)

        assertFalse(pdf.contains(" Tj"))
    }

    @Test
    fun `failed recognition names the page and leaves no file`() {
        val target = FakeTarget()

        val failure =
            assertThrows(RecognitionException::class.java) {
                runBlocking {
                    exporter { if (it.photo == "b") throw OcrException("failed") }
                        .export(draft, target) { _, _ -> }
                }
            }

        assertEquals(2, failure.page)
        assertFalse(target.opened)
        assertTrue(target.deleted)
        assertEquals(emptyList<String>(), cached())
    }

    @Test
    fun `stored text is used and only the other pages are recognised`() {
        val recognised = mutableListOf<String>()
        val exporter =
            PdfExporter(
                temporary.root,
                { page, format, withText ->
                    if (withText) recognised += page.photo
                    EncodedPage(ByteArray(4), 10, 14, format.shortMm, format.longMm)
                },
                storedText = { page, _ -> words.takeIf { page.photo == "b" } },
            )

        val pdf = export(exporter)

        assertEquals(listOf("a", "c"), recognised)
        assertEquals(1, Regex("<00480069> Tj").findAll(pdf).count())
    }

    @Test
    fun `an export without text ignores stored text`() {
        val exporter =
            PdfExporter(
                temporary.root,
                { _, format, _ -> EncodedPage(ByteArray(4), 10, 14, format.shortMm, format.longMm) },
                storedText = { _, _ -> words },
            )

        assertFalse(export(exporter, withText = false).contains(" Tj"))
    }

    @Test
    fun `old export files are removed and other files stay`() {
        val old = File(temporary.root, "export-123.pdf").apply { writeText("part") }
        val other = File(temporary.root, "other.pdf").apply { writeText("keep") }

        exporter().deleteLeftovers()

        assertFalse(old.exists())
        assertTrue(other.exists())
    }

    @Test
    fun `a page that waited too long for the renderer is rendered again`() {
        val target = FakeTarget()
        var busy = 2

        runBlocking {
            exporter(render = { if (busy-- > 0) throw RenderBusyException() }).export(draft, target) { _, _ -> }
        }

        assertEquals(listOf("a", "b", "c"), rendered)
        assertTrue(target.written.size() > 0)
    }
}

class RetypedExportTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val draft = Draft(pages = listOf(Page("a"), Page("b")))
    private val word = Word("Hi", Box(0.1, 0.1, 0.2, 0.2), 1f)
    private val set = SetPage(listOf(SetLine(listOf(SetWord(word, 0.1, 0.2, 0.1, Face(0.05, 1.0, 0))), 0.05)))
    private val asked = mutableListOf<String>()

    private fun page(set: SetPage? = null) = EncodedPage(ByteArray(3), 10, 14, 210.0, 297.0, set = set)

    private fun exporter(retype: suspend (Page) -> EncodedPage?) =
        PdfExporter(
            temporary.root,
            { page, _, _ ->
                asked += page.photo
                page()
            },
            // As the finisher does: no retyping in an export without text.
            finish = { page, _, withText -> if (withText) retype(page) else null },
        )

    private fun export(
        exporter: PdfExporter,
        withText: Boolean = true,
    ): String {
        val target = FakeTarget()
        runBlocking { exporter.export(draft, target, withText) { _, _ -> } }
        return target.written.toString(Charsets.ISO_8859_1.name())
    }

    @Test
    fun `a retyped page takes the place of its picture`() {
        val pdf = export(exporter { if (it.photo == "a") page(set) else null })

        assertEquals(listOf("b"), asked)
        assertEquals(1, Regex("/Font << /F1 \\d+ 0 R >>").findAll(pdf).count())
        assertTrue(pdf.contains("NotoSans-Regular"))
    }

    @Test
    fun `an export without text has no retyped text`() {
        val pdf = export(exporter { page(set) }, withText = false)

        assertEquals(listOf("a", "b"), asked)
        assertFalse(pdf.contains("/Font"))
    }

    @Test
    fun `the finisher is told that no text is wanted, and its page takes the place of the picture`() {
        val wanted = mutableListOf<Boolean>()
        val exporter =
            PdfExporter(temporary.root, { page, _, _ ->
                asked += page.photo
                page()
            }, finish = { each, _, withText ->
                wanted += withText
                page().takeIf { each.photo == "a" }
            })

        export(exporter, withText = false)

        assertEquals(listOf(false, false), wanted)
        assertEquals(listOf("b"), asked)
    }

    @Test
    fun `a retyped page whose text cannot be read gives the known question`() {
        val target = FakeTarget()

        val error =
            assertThrows(RecognitionException::class.java) {
                runBlocking { exporter { throw OcrException("no") }.export(draft, target) { _, _ -> } }
            }

        assertEquals(1, error.page)
        assertTrue(target.deleted)
    }
}
