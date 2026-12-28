package de.majuwa.android.pdfscan.draft

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

private const val PHOTO = "photo"

class ScanSessionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "scan") }
    private var names = 0

    /** A photo in these tests is a file that starts with "photo". */
    private fun session() =
        ScanSession(
            store = DraftStore(folder),
            isPhoto = { it.readText().startsWith(PHOTO) },
            lane = Dispatchers.Unconfined,
            newName = { "p${++names}" },
        )

    private fun loadedSession() = session().also { runBlocking { it.load() } }

    private fun ScanSession.pages(): List<String> = runBlocking { draft()?.pages.orEmpty().map { it.photo } }

    private fun source(content: String): () -> InputStream? = { content.byteInputStream() }

    private fun photos(): List<String> =
        folder
            .list()
            .orEmpty()
            .filter { it != "draft.json" }
            .sorted()

    private fun add(
        session: ScanSession,
        count: Int,
    ) = runBlocking { session.import(List(count) { source(PHOTO) }) }

    @Test
    fun `a change is stored and survives a restart`() {
        val session = loadedSession()
        add(session, 2)
        runBlocking { session.edit { it.move("p2", -1).update("p1") { page -> page.copy(quarterTurns = 1) } } }

        val restarted = loadedSession()

        assertEquals(listOf("p2", "p1"), restarted.pages())
        assertEquals(1, runBlocking { restarted.draft() }?.pages?.last()?.quarterTurns)
    }

    @Test
    fun `deleting a page removes its photo and no other`() {
        val session = loadedSession()
        add(session, 3)

        runBlocking { session.delete("p2") }

        assertEquals(listOf("p1", "p3"), session.pages())
        assertEquals(listOf("p1", "p3"), photos())
    }

    @Test
    fun `a delete that cannot be stored keeps the photo and the page`() {
        val session = loadedSession()
        add(session, 1)
        // A folder in the way of the temporary file makes saving fail.
        File(folder, "draft.json.tmp").mkdir()

        assertThrows(IOException::class.java) { runBlocking { session.delete("p1") } }

        assertEquals(listOf("p1"), session.pages())
        assertTrue(File(folder, "p1").exists())
    }

    @Test
    fun `picked photos are added in order and unreadable ones are counted`() {
        val session = loadedSession()
        val failing =
            object : InputStream() {
                override fun read(): Int = throw IOException("gone")
            }

        val failed =
            runBlocking {
                session.import(
                    listOf(source("photo a"), { failing }, source("no image"), { null }, source("photo b")),
                )
            }

        assertEquals(3, failed)
        assertEquals(listOf("p1", "p5"), session.pages())
        assertEquals(listOf("p1", "p5"), photos())
        assertArrayEquals("photo b".toByteArray(), session.photoFile("p5").readBytes())
    }

    @Test
    fun `a confirmed photo becomes the last page`() {
        val session = loadedSession()
        add(session, 1)
        val file = runBlocking { session.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)

        val result = runBlocking { session.captureFinished(true) }

        assertEquals(CaptureResult.Added(file.name), result)
        assertEquals(listOf("p1", file.name), session.pages())
        assertNull(runBlocking { session.draft() }?.pendingCapture)
    }

    @Test
    fun `the pending name is stored before the camera opens`() {
        val session = loadedSession()

        val file = runBlocking { session.prepareCapture() } ?: error("no file")

        assertEquals(file.name, runBlocking { loadedSession().draft() }?.pendingCapture)
    }

    @Test
    fun `a second capture is refused until the first one came back`() {
        val session = loadedSession()
        val first = runBlocking { session.prepareCapture() } ?: error("no file")
        first.writeText(PHOTO)

        assertNull(runBlocking { session.prepareCapture() })
        assertTrue(first.exists())

        runBlocking { session.captureFinished(true) }
        val second = runBlocking { session.prepareCapture() } ?: error("no file")

        assertTrue(second.name != first.name)
        assertTrue(first.exists())
    }

    @Test
    fun `a capture that never came back is replaced by one with a new name`() {
        val lost = runBlocking { loadedSession().prepareCapture() } ?: error("no file")
        lost.writeText(PHOTO)

        val file = runBlocking { loadedSession().prepareCapture() } ?: error("no file")

        assertTrue(file.name != lost.name)
        assertFalse(lost.exists())
        assertEquals(file.name, runBlocking { loadedSession().draft() }?.pendingCapture)
    }

    @Test
    fun `a cancelled capture leaves nothing`() {
        val session = loadedSession()
        val file = runBlocking { session.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)

        val result = runBlocking { session.captureFinished(false) }

        assertEquals(CaptureResult.Nothing, result)
        assertEquals(emptyList<String>(), session.pages())
        assertEquals(emptyList<String>(), photos())
    }

    @Test
    fun `an empty or broken file is removed and reported`() {
        for (content in listOf("", "broken")) {
            val session = loadedSession()
            val file = runBlocking { session.prepareCapture() } ?: error("no file")
            file.writeText(content)

            assertEquals(CaptureResult.Unreadable, runBlocking { session.captureFinished(true) })
            assertFalse(file.exists())
            assertEquals(emptyList<String>(), session.pages())
        }
    }

    @Test
    fun `without a camera app the pending name is cleared`() {
        val session = loadedSession()
        runBlocking {
            session.prepareCapture()
            session.captureFinished(false)
        }

        assertNull(runBlocking { loadedSession().draft() }?.pendingCapture)
    }

    @Test
    fun `a result after a restart adds the photo to the stored pages`() {
        val first = loadedSession()
        add(first, 2)
        val file = runBlocking { first.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)

        val restarted = loadedSession()
        runBlocking { restarted.captureFinished(true) }

        assertEquals(listOf("p1", "p2", file.name), restarted.pages())
    }

    @Test
    fun `a result before the scan is loaded waits for it`() {
        val first = loadedSession()
        add(first, 2)
        val file = runBlocking { first.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)

        val restarted = session()
        runBlocking {
            val result = launch { restarted.captureFinished(true) }
            yield()
            assertEquals(ScanState.Loading, restarted.state.value)
            assertFalse(result.isCompleted)
            restarted.load()
            result.join()
        }

        assertEquals(listOf("p1", "p2", file.name), restarted.pages())
    }

    @Test
    fun `a second load keeps the scan, an open capture and a photo that is being written`() {
        val session = loadedSession()
        add(session, 1)
        val pending = runBlocking { session.prepareCapture() } ?: error("no file")
        val written = File(folder, "half-written")
        written.writeText(PHOTO)

        runBlocking { session.load() }

        assertTrue(written.exists())
        assertEquals(listOf("p1"), session.pages())
        assertEquals(pending.name, runBlocking { session.draft() }?.pendingCapture)
        assertNull(runBlocking { session.prepareCapture() })
    }

    @Test
    fun `only the owner can give up its capture`() {
        val session = loadedSession()
        val owner = Any()
        runBlocking { session.prepareCapture(owner) } ?: error("no file")

        session.abandonCapture(Any())
        assertNull(runBlocking { session.prepareCapture(Any()) })

        session.abandonCapture(owner)
        assertTrue(runBlocking { session.prepareCapture(Any()) } != null)
    }

    @Test
    fun `a result after its owner was gone still adds the page`() {
        val session = loadedSession()
        val owner = Any()
        val file = runBlocking { session.prepareCapture(owner) } ?: error("no file")
        session.abandonCapture(owner)
        file.writeText(PHOTO)

        val result = runBlocking { session.captureFinished(true, file.name) }

        assertEquals(CaptureResult.Added(file.name), result)
        assertEquals(listOf(file.name), session.pages())
        assertNull(runBlocking { session.draft() }?.pendingCapture)
    }

    @Test
    fun `the late result of a replaced capture leaves the newer one open`() {
        val session = loadedSession()
        val owner = Any()
        val old = runBlocking { session.prepareCapture(owner) } ?: error("no file")
        old.writeText(PHOTO)
        session.abandonCapture(owner)
        val newer = runBlocking { session.prepareCapture(Any()) } ?: error("no file")

        assertEquals(CaptureResult.Added(old.name), runBlocking { session.captureFinished(true, old.name) })

        assertEquals(newer.name, runBlocking { session.draft() }?.pendingCapture)
        assertNull(runBlocking { session.prepareCapture(Any()) })

        newer.writeText(PHOTO)
        runBlocking { session.captureFinished(true, newer.name) }
        assertEquals(listOf(old.name, newer.name), session.pages())
    }

    @Test
    fun `nothing can be added to an unreadable scan until a new one starts`() {
        folder.mkdirs()
        File(folder, "draft.json").writeText("{broken")
        File(folder, "old.jpg").writeText(PHOTO)
        val session = loadedSession()

        assertEquals(ScanState.Unreadable, session.state.value)
        assertNull(runBlocking { session.prepareCapture() })
        assertEquals(0, add(session, 1))
        assertEquals("{broken", File(folder, "draft.json").readText())
        assertEquals(listOf("old.jpg"), photos())

        runBlocking { session.newScan() }

        assertEquals(ScanState.Ready(Draft()), session.state.value)
        assertEquals(emptyList<String>(), photos())
    }
}
