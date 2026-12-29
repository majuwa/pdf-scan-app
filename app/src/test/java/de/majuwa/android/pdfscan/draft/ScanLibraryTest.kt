package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ScanLibraryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { temporary.root }
    private var time = 1_000L

    private fun library() =
        ScanLibrary(
            root,
            newSession = { ScanSession(it, isPhoto = { true }, lane = Dispatchers.Unconfined) },
            lane = Dispatchers.Unconfined,
            now = { ++time },
        )

    /** Every file below the root with its content. */
    private fun everything(): Map<String, String> =
        root.walk().filter { it.isFile }.associate { it.relativeTo(root).path to it.readText() }

    private fun file(
        path: String,
        content: String = path,
    ): File =
        File(root, path).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    /** The scan as the version before this one stored it. */
    private fun oldScan() {
        file(
            "scan/draft.json",
            "{\"pages\":[{\"photo\":\"photo-a\",\"shots\":[{\"photo\":\"photo-b\"}]}],\"format\":{\"type\":\"a5\"}," +
                "\"pendingCapture\":\"c.jpg\",\"version\":3}",
        )
        listOf("photo-a", "photo-b", "c.jpg", "reading-photo-a.json", "model-photo-a.json").forEach {
            file("scan/$it")
        }
    }

    private fun ScanLibrary.draft(id: String): Draft? =
        runBlocking {
            val session = checkNotNull(session(id))
            session.load()
            session.draft()
        }

    private fun ScanLibrary.ids() = runBlocking { list().map { it.id } }

    /** A stored scan with one page whose draft was changed at [changed]. */
    private fun stored(
        id: String,
        changed: Long,
    ) {
        val folder = File(root, "scans/$id").apply { mkdirs() }
        DraftStore(folder).create(Draft(pages = listOf(Page("photo-$id"))))
        file("scans/$id/photo-$id")
        File(folder, "draft.json").setLastModified(changed)
    }

    @Test
    fun `the scan of the version before is listed and opened with every file unchanged`() {
        oldScan()
        val before = everything()
        val library = library()

        val id = runBlocking { library.startId() }
        val listed = runBlocking { library.list() }.single()
        val draft = library.draft(id)

        assertEquals(FIRST_SCAN_ID, id)
        assertEquals(1, listed.pages)
        assertTrue(listed.readable)
        assertEquals(PageFormat.A5, draft?.format)
        assertEquals(listOf("photo-a", "photo-b"), draft?.pages?.single()?.photos)
        assertEquals("c.jpg", draft?.pendingCapture)
        assertEquals(before, everything())
    }

    @Test
    fun `without any scan an empty one is made and used again`() {
        val library = library()

        val first = runBlocking { library.startId() }
        val again = runBlocking { library.create() }

        assertEquals(first, again)
        assertEquals(listOf(first), library.ids())
        assertFalse(File(root, "scan").exists())
        assertEquals(Draft(created = 1_002), library.draft(first))
    }

    @Test
    fun `a new scan keeps the old ones`() {
        oldScan()
        val before = everything()
        val library = library()

        val new = runBlocking { library.create() }

        assertNotEquals(FIRST_SCAN_ID, new)
        assertEquals(before, everything().filterKeys { it.startsWith("scan/") })
        assertEquals(2, library.ids().size)
    }

    @Test
    fun `a named scan, one with a pending capture or one with a photo in work is not used as new`() {
        val library = library()
        val named = runBlocking { library.create() }
        runBlocking { library.rename(named, "Heft") }

        val second = runBlocking { library.create() }
        assertNotEquals(named, second)
        file("scans/$second/photo-being-imported")
        val third = runBlocking { library.create() }
        assertNotEquals(second, third)
        runBlocking {
            val session = checkNotNull(library.session(third))
            session.load()
            session.prepareCapture()
        }

        assertNotEquals(third, runBlocking { library.create() })
    }

    @Test
    fun `the most recently changed scan is first`() {
        stored("scan-1", 2_000_000)
        stored("scan-2", 3_000_000)
        stored("scan-3", 1_000_000)

        assertEquals(listOf("scan-2", "scan-1", "scan-3"), library().ids())
    }

    @Test
    fun `the last opened scan is the start, and the newest when it is gone`() {
        stored("scan-1", 1_000_000)
        stored("scan-2", 2_000_000)
        runBlocking { library().opened("scan-1") }

        assertEquals("scan-1", runBlocking { library().startId() })
        runBlocking { library().delete("scan-1") }

        assertEquals("scan-2", runBlocking { library().startId() })
    }

    @Test
    fun `a damaged scan is listed and stays, and the others can be opened`() {
        file("scan/draft.json", "{broken")
        file("scan/photo-a")
        stored("scan-1", 2_000_000)
        val before = everything()
        val library = library()

        val listed = runBlocking { library.list() }
        val new = runBlocking { library.create() }

        assertEquals(setOf("scan-1", "scan"), listed.map { it.id }.toSet())
        assertFalse(listed.single { it.id == "scan" }.readable)
        assertNull(library.draft("scan"))
        assertEquals(1, library.draft("scan-1")?.pages?.size)
        assertEquals(before, everything().filterKeys { !it.startsWith("scans/$new") })
    }

    @Test
    fun `a scan that is not open is renamed, and the name survives a restart`() {
        oldScan()

        runBlocking { library().rename("scan", "  Rhin\nluch ") }

        assertEquals("Rhinluch", runBlocking { library().list() }.single().name)
        assertTrue(File(root, "scan/photo-a").exists())
        runBlocking { library().rename("scan", " ") }
        assertNull(runBlocking { library().list() }.single().name)
    }

    @Test
    fun `a name has at most 80 characters and no half one`() {
        assertEquals(80, validName("x".repeat(200))?.length)
        assertEquals("x".repeat(79), validName("x".repeat(79) + "\uD83D\uDE00"))
        assertNull(validName(" \t "))
    }

    @Test
    fun `deleting removes all files of one scan and of no other`() {
        oldScan()
        stored("scan-1", 2_000_000)
        stored("scan-2", 3_000_000)
        val before = everything()
        val library = library()

        runBlocking { library.delete("scan-1") }

        assertEquals(before.filterKeys { !it.startsWith("scans/scan-1/") }, everything())
        assertEquals(setOf("scan", "scan-2"), library.ids().toSet())
        assertEquals(ScanState.Deleted, library.session("scan-1")?.state?.value)
        runBlocking { library.delete(FIRST_SCAN_ID) }
        assertFalse(File(root, "scan").exists())
        assertEquals(listOf("scan-2"), library.ids())
    }

    @Test
    fun `an unreadable scan can be deleted`() {
        file("scan/draft.json", "{broken")
        val library = library()

        runBlocking { library.delete("scan") }

        assertEquals(emptyList<String>(), library.ids())
    }

    @Test
    fun `what an interrupted delete left is removed and nothing else`() {
        file("scans/.trash-1/photo")
        stored("scan-1", 1_000_000)
        file("scans/open", "scan-1")

        runBlocking { library().clearTrash() }

        assertEquals(setOf("scan-1", "open"), File(root, "scans").list().orEmpty().toSet())
    }

    @Test
    fun `an id that leads elsewhere is refused`() {
        val library = library()

        listOf("..", "scan-/..", "../scan", "scans", "", ".trash-1", "scan-a/../..").forEach {
            assertNull(it, library.session(it))
            assertNull(it, library.photoFile(it, "p"))
        }
    }

    @Test
    fun `everyone gets the same session of a scan`() {
        val library = library()

        val sessions = runBlocking(Dispatchers.Default) { List(8) { async { library.session("scan") } }.awaitAll() }

        sessions.forEach { assertSame(sessions.first(), it) }
    }

    @Test
    fun `an empty scan that is used again has the date and format of a new one`() {
        val library = library()
        val first = runBlocking { library.create() }
        val made = checkNotNull(library.draft(first)).created
        runBlocking { checkNotNull(library.session(first)).edit { it.copy(format = PageFormat.A5) } }

        val again = runBlocking { library.create() }

        assertEquals(first, again)
        assertEquals(PageFormat.A4, library.draft(again)?.format)
        assertTrue(checkNotNull(library.draft(again)).created > made)
    }

    @Test
    fun `a new scan that cannot be stored leaves no entry`() {
        val folder = File(root, "scans/scan-full")
        folder.parentFile?.mkdirs()
        val full = DraftStore(folder, sync = { throw IOException("full") })

        assertThrows(IOException::class.java) { full.create(Draft()) }

        assertEquals(emptyList<String>(), library().ids())
        assertEquals(
            emptyList<String>(),
            folder.parentFile
                ?.list()
                .orEmpty()
                .toList(),
        )
    }
}
