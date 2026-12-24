package de.majuwa.android.pdfscan.render

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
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
        render: suspend (Page) -> Unit = {},
    ) = PdfExporter(temporary.root, { page, format ->
        render(page)
        rendered += page.photo
        EncodedPage(ByteArray(jpegSize), 10, 14, format.shortMm, format.longMm)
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

    @Test
    fun `old export files are removed and other files stay`() {
        val old = File(temporary.root, "export-123.pdf").apply { writeText("part") }
        val other = File(temporary.root, "other.pdf").apply { writeText("keep") }

        exporter().deleteLeftovers()

        assertFalse(old.exists())
        assertTrue(other.exists())
    }
}
