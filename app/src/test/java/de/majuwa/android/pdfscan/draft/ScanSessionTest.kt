package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds

private const val PHOTO = "photo"

class ScanSessionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "scan") }
    private var names = 0

    /** A photo in these tests is a file that starts with "photo". */
    private fun session(
        lane: CoroutineDispatcher = Dispatchers.Unconfined,
        isPhoto: (File) -> Boolean = { it.readText().startsWith(PHOTO) },
    ) = ScanSession(
        store = DraftStore(folder.apply { mkdirs() }),
        isPhoto = isPhoto,
        lane = lane,
        newName = { "p${++names}" },
    )

    private fun loadedSession() = session().also { runBlocking { it.load() } }

    private suspend fun ScanSession.deleteScan() = deleteAll(File(temporary.root, "trash"))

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
        assertTrue(lost.exists())
        assertEquals(file.name, runBlocking { loadedSession().draft() }?.pendingCapture)
        // Removed by the load of the line above.
        assertFalse(lost.exists())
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
    fun `a result of the last process adds its photo after its capture was replaced`() {
        val old = runBlocking { loadedSession().prepareCapture() } ?: error("no file")
        old.writeText(PHOTO)
        val restarted = loadedSession()
        runBlocking { restarted.prepareCapture() } ?: error("no file")

        val result = runBlocking { restarted.captureFinished(true, old.name) }

        assertEquals(CaptureResult.Added(old.name), result)
    }

    @Test
    fun `a cancelled import leaves no file`() {
        val session = loadedSession()

        runBlocking {
            lateinit var import: Job
            import =
                launch(start = CoroutineStart.LAZY) {
                    session.import(
                        listOf({
                            import.cancel()
                            PHOTO.byteInputStream()
                        }),
                    )
                }
            import.join()
        }

        assertEquals(emptyList<String>(), session.pages())
        assertEquals(emptyList<String>(), photos())
    }

    @Test
    fun `a late result does not free the lock of a capture that is being prepared`() {
        val queue = ArrayDeque<Runnable>()
        val lane =
            object : CoroutineDispatcher() {
                override fun dispatch(
                    context: CoroutineContext,
                    block: Runnable,
                ) {
                    queue.add(block)
                }
            }

        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
        val session = session(lane)

        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined)
            scope.launch { session.load() }
            drain()
            val owner = Any()
            val first = scope.async { session.prepareCapture(owner) }
            drain()
            val old = first.await() ?: error("no file")
            old.writeText(PHOTO)
            session.abandonCapture(owner)

            // The result is queued first, when the lock already belongs to the next capture.
            val result = scope.async { session.captureFinished(true, old.name) }
            val next = scope.async { session.prepareCapture(Any()) }
            drain()
            result.await()
            next.await() ?: error("no file")
            val third = scope.async { session.prepareCapture(Any()) }
            drain()

            assertNull(third.await())
        }
    }

    @Test
    fun `a result with a path instead of a name is ignored`() {
        val session = loadedSession()
        val outside = temporary.newFile("outside")

        runBlocking { session.captureFinished(false, "../outside") }

        assertTrue(outside.exists())
    }

    @Test
    fun `a result that is delivered twice changes nothing the second time`() {
        val session = loadedSession()
        val file = runBlocking { session.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)
        runBlocking { session.captureFinished(true, file.name) }

        for (success in listOf(true, false)) {
            assertEquals(CaptureResult.Nothing, runBlocking { session.captureFinished(success, file.name) })
        }

        assertEquals(listOf(file.name), session.pages())
        assertTrue(file.exists())
    }

    @Test
    fun `an import whose photo a new scan removed is not added`() {
        lateinit var session: ScanSession
        session =
            session(isPhoto = {
                runBlocking { session.deleteScan() }
                true
            })
        runBlocking { session.load() }

        val failed = add(session, 1)

        assertEquals(1, failed)
        assertEquals(emptyList<String>(), session.pages())
    }

    @Test
    fun `nothing can be added to an unreadable scan, which can be deleted`() {
        folder.mkdirs()
        File(folder, "draft.json").writeText("{broken")
        File(folder, "old.jpg").writeText(PHOTO)
        val session = loadedSession()

        assertEquals(ScanState.Unreadable, session.state.value)
        assertNull(runBlocking { session.prepareCapture() })
        assertEquals(1, add(session, 1))
        assertEquals("{broken", File(folder, "draft.json").readText())
        assertEquals(listOf("old.jpg"), photos())

        runBlocking { session.deleteScan() }

        assertEquals(ScanState.Deleted, session.state.value)
        assertFalse(folder.exists())
    }

    private val found = Quad(Point(0.2, 0.2), Point(0.8, 0.2), Point(0.8, 0.8), Point(0.2, 0.8))

    private fun suggesting(
        outline: Quad?,
        suggest: suspend (File) -> Quad? = { outline },
    ) = ScanSession(
        store = DraftStore(folder.apply { mkdirs() }),
        isPhoto = { it.readText().startsWith(PHOTO) },
        lane = Dispatchers.Unconfined,
        newName = { "p${++names}" },
        suggest = suggest,
        suggestTimeout = 200.milliseconds,
    ).also { runBlocking { it.load() } }

    private fun ScanSession.outlines() = runBlocking { draft()?.pages.orEmpty().map { it.outline } }

    @Test
    fun `a new page gets the suggested outline, imported or taken`() {
        val session = suggesting(found)
        add(session, 1)
        val file = runBlocking { session.prepareCapture() } ?: error("no file")
        file.writeText(PHOTO)
        runBlocking { session.captureFinished(true) }
        // A taken photo is stored before its outline is looked for.
        assertEquals(listOf(found, Quad.DEFAULT), session.outlines())

        runBlocking { session.suggestOutline(file.name) }

        assertEquals(listOf(found, found), session.outlines())
    }

    @Test
    fun `an imported page is stored before its outline is looked for`() {
        var stored = emptyList<Page>()
        val session =
            suggesting(null) { photo ->
                stored = DraftStore(folder).let { (it.load() as LoadResult.Loaded).draft.pages }
                found.takeIf { photo.name == "p1" }
            }

        add(session, 1)

        assertEquals(listOf(Page("p1")), stored)
        assertEquals(listOf(found), session.outlines())
    }

    @Test
    fun `a suggestion does not overwrite an outline that the user set meanwhile`() {
        val own = found.copy(topLeft = Point(0.1, 0.1))
        lateinit var session: ScanSession
        session =
            suggesting(null) {
                session.edit { draft -> draft.update("p1") { it.copy(outline = own) } }
                found
            }

        add(session, 1)

        assertEquals(listOf(own), session.outlines())
    }

    @Test
    fun `a suggestion that takes too long is given up`() {
        val never = CompletableDeferred<Quad>()
        val session = suggesting(null) { never.await() }

        assertEquals(0, add(session, 1))

        assertEquals(listOf(Quad.DEFAULT), session.outlines())
    }

    @Test
    fun `a second tap on split does not make a third page`() {
        val session = loadedSession()
        add(session, 1)
        val seen = runBlocking { session.draft() }?.pages.orEmpty().single()

        runBlocking {
            session.split(seen)
            session.split(seen)
        }

        assertEquals(2, session.outlines().size)
    }

    @Test
    fun `without a usable suggestion the default outline stays`() {
        val point = Point(0.5, 0.5)
        for (outline in listOf(null, Quad(point, point, point, point))) {
            val session = suggesting(outline)
            add(session, 1)

            assertEquals(Quad.DEFAULT, session.outlines().last())
        }
    }

    @Test
    fun `deleting one half of a split page keeps the photo for the other`() {
        val session = loadedSession()
        add(session, 1)
        runBlocking { session.split(checkNotNull(session.draft()).pages.single()) }
        val (first, second) = runBlocking { session.draft() }?.pages.orEmpty()
        assertEquals(first.photo, second.photo)

        runBlocking { session.delete(first.id) }

        assertEquals(listOf("p1"), photos())
        assertEquals(listOf(second), runBlocking { loadedSession().draft() }?.pages)

        runBlocking { session.delete(second.id) }

        assertEquals(emptyList<String>(), photos())
    }

    private fun ScanSession.shots(id: String): List<String> =
        runBlocking {
            draft()
                ?.pages
                .orEmpty()
                .first { it.id == id }
                .shots
                .map { it.photo }
        }

    private fun ScanSession.takeShot(page: String): CaptureResult =
        runBlocking {
            val file = checkNotNull(prepareCapture())
            file.writeText(PHOTO)
            captureFinished(true, file.name, page)
        }

    @Test
    fun `a photo taken for a page becomes its shot`() {
        val session = loadedSession()
        add(session, 2)

        val result = session.takeShot("p2")

        assertEquals(CaptureResult.ShotAdded("p2", "p3.jpg"), result)
        assertEquals(listOf("p1", "p2"), session.pages())
        assertEquals(listOf("p3.jpg"), session.shots("p2"))
        // A result delivered twice changes nothing.
        assertEquals(CaptureResult.Nothing, runBlocking { session.captureFinished(true, "p3.jpg", "p2") })
        assertEquals(listOf("p3.jpg"), session.shots("p2"))
    }

    @Test
    fun `a shot for a page that is gone or full is removed`() {
        val session = loadedSession()
        add(session, 1)
        repeat(2) { session.takeShot("p1") }

        assertEquals(CaptureResult.Nothing, session.takeShot("p1"))
        assertEquals(CaptureResult.Nothing, session.takeShot("gone"))

        assertEquals(listOf("p1"), session.pages())
        assertEquals(listOf("p1", "p2.jpg", "p3.jpg"), photos())
    }

    @Test
    fun `picked photos become shots up to the limit and the rest are counted`() {
        val session = loadedSession()
        add(session, 1)
        val failing = { null as InputStream? }

        val failed =
            runBlocking { session.import(listOf(source(PHOTO), failing, source(PHOTO), source(PHOTO)), "p1") }

        assertEquals(2, failed)
        assertEquals(listOf("p2", "p4"), session.shots("p1"))
        assertEquals(listOf("p1", "p2", "p4"), photos())
    }

    @Test
    fun `removing a shot deletes its file`() {
        val session = loadedSession()
        add(session, 1)
        runBlocking { session.import(listOf(source(PHOTO), source(PHOTO)), "p1") }

        runBlocking { session.removeShot("p1", "p2") }

        assertEquals(listOf("p3"), session.shots("p1"))
        assertEquals(listOf("p1", "p3"), photos())
    }

    @Test
    fun `deleting a page removes the files of all its shots`() {
        val session = loadedSession()
        add(session, 2)
        runBlocking { session.import(listOf(source(PHOTO), source(PHOTO)), "p1") }

        runBlocking { session.delete("p1") }

        assertEquals(listOf("p2"), photos())
    }

    @Test
    fun `halves of a split page share the files of all shots`() {
        val session = loadedSession()
        add(session, 1)
        runBlocking {
            session.import(listOf(source(PHOTO)), "p1")
            session.split(checkNotNull(session.draft()).pages.single())
        }
        val (left, right) = checkNotNull(runBlocking { session.draft() }).pages

        runBlocking {
            session.delete(left.id)
            assertEquals(listOf("p1", "p2"), photos())
            session.delete(right.id)
        }

        assertEquals(emptyList<String>(), photos())
    }

    @Test
    fun `an outline is suggested for a shot only while it has none`() {
        val found = Quad(Point(0.1, 0.1), Point(0.9, 0.1), Point(0.9, 0.9), Point(0.1, 0.9))
        val session =
            ScanSession(
                store = DraftStore(folder.apply { mkdirs() }),
                isPhoto = { true },
                lane = Dispatchers.Unconfined,
                newName = { "p${++names}" },
                suggest = { found },
            )
        runBlocking { session.load() }
        add(session, 1)
        runBlocking { session.import(listOf(source(PHOTO)), "p1") }

        fun shot() =
            runBlocking { session.draft() }
                ?.pages
                ?.single()
                ?.shots
                ?.single()
        assertEquals(found, shot()?.outline)

        val set = Quad.DEFAULT
        runBlocking {
            session.edit { it.update("p1") { page -> page.withOutline("p2", set) } }
            session.suggestOutline("p1", "p2")
        }

        assertEquals(set, shot()?.outline)
    }

    @Test
    fun `a new scan during an import of shots keeps none of them`() {
        val session = loadedSession()
        add(session, 1)
        val interrupting: () -> InputStream? = {
            runBlocking { session.deleteScan() }
            PHOTO.byteInputStream()
        }

        val failed = runBlocking { session.import(listOf(interrupting), "p1") }

        assertEquals(1, failed)
        assertEquals(emptyList<String>(), photos())
    }

    @Test
    fun `whatever arrives after a delete stores nothing and makes no folder`() {
        val session = loadedSession()
        add(session, 1)
        val file = runBlocking { session.prepareCapture() } ?: error("no file")

        runBlocking {
            session.deleteScan()
            assertEquals(CaptureResult.Nothing, session.captureFinished(true, file.name))
            assertNull(session.prepareCapture(Any()))
            assertEquals(1, session.import(listOf(source(PHOTO))))
            session.edit { it.copy(name = "late") }
            session.suggestOutline("p1")
            session.delete("p1")
        }

        assertEquals(ScanState.Deleted, session.state.value)
        assertFalse(folder.exists())
    }

    @Test
    fun `a delete runs after the change in front of it and before the one behind`() {
        val lane = QueuedDispatcher()
        val session = session(lane)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { session.load() }
        lane.runAll()
        val first = scope.launch { session.edit { it.copy(name = "a") } }
        val delete = scope.launch { session.deleteScan() }
        val late = scope.launch { session.edit { it.copy(name = "b") } }

        lane.runAll()

        assertTrue(first.isCompleted && delete.isCompleted && late.isCompleted)
        assertEquals(ScanState.Deleted, session.state.value)
        assertFalse(folder.exists())
    }

    @Test
    fun `an import that is interrupted by a delete stores nothing`() {
        val session = loadedSession()
        val deleting: () -> InputStream? = {
            runBlocking { session.deleteScan() }
            PHOTO.byteInputStream()
        }

        val failed = runBlocking { session.import(listOf(deleting, source(PHOTO))) }

        assertEquals(2, failed)
        assertFalse(folder.exists())
    }

    @Test
    fun `a delete that fails leaves the scan as it was`() {
        val session = loadedSession()
        add(session, 1)
        val blocked = temporary.newFile("blocked")

        assertThrows(IOException::class.java) { runBlocking { session.deleteAll(File(blocked, "trash")) } }

        assertEquals(listOf("p1"), session.pages())
        assertEquals(listOf("p1"), photos())
    }

    @Test
    fun `a scan whose folder is gone is deleted`() {
        val session = ScanSession(DraftStore(File(temporary.root, "none")), isPhoto = { true })

        runBlocking { session.load() }

        assertEquals(ScanState.Deleted, session.state.value)
    }

    /** Runs nothing until it is told to. */
    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            queue.add(block)
        }

        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    @Test
    fun `photos picked for a deleted scan count as not added`() {
        val session = loadedSession()
        runBlocking { session.deleteScan() }

        assertEquals(2, runBlocking { session.import(List(2) { source(PHOTO) }) })
    }
}
