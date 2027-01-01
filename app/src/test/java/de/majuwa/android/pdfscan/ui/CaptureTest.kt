package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.DraftStore
import de.majuwa.android.pdfscan.draft.ScanLibrary
import de.majuwa.android.pdfscan.draft.ScanSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

class CaptureTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val session by lazy {
        ScanSession(DraftStore(temporary.root), { true }, Dispatchers.Unconfined)
            .also { runBlocking { it.load() } }
    }

    @Test
    fun `without a camera app the capture is given up and can be tried again`() {
        var asked: File? = null

        val opened =
            runBlocking {
                session.capture {
                    asked = it
                    throw ActivityNotFoundException()
                }
            }

        assertFalse(opened)
        assertNull(runBlocking { session.draft() }?.pendingCapture)
        assertFalse(checkNotNull(asked).exists())
        assertTrue(runBlocking { session.prepareCapture() } != null)
    }

    @Test
    fun `without the camera permission the capture is given up and can be tried again`() {
        val opened = runBlocking { session.capture { throw SecurityException() } }

        assertFalse(opened)
        assertNull(runBlocking { session.draft() }?.pendingCapture)
        assertTrue(runBlocking { session.prepareCapture() } != null)
    }

    @Test
    fun `without a camera app a cancelled caller does not keep the button blocked`() {
        // A lane of its own, so that the cancelled caller cannot continue on it.
        val lane = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        lane.use {
            val session = ScanSession(DraftStore(temporary.root), { true }, lane)
            val owner = Any()
            runBlocking {
                session.load()
                launch {
                    session.capture(owner) {
                        cancel()
                        throw ActivityNotFoundException()
                    }
                }.join()

                assertTrue(session.prepareCapture(owner) != null)
            }
        }
    }

    @Test
    fun `a second tap does not open the camera again`() {
        val launched = mutableListOf<String>()

        runBlocking {
            assertTrue(session.capture { launched += it.name })
            assertTrue(session.capture { launched += it.name })
        }

        assertEquals(1, launched.size)
    }

    private val library by lazy {
        ScanLibrary(
            File(temporary.root, "files").apply { mkdirs() },
            newSession = { ScanSession(it, { true }, Dispatchers.Unconfined) },
            lane = Dispatchers.Unconfined,
        )
    }

    /** A capture asked of the scan [id], with the photo that the camera app wrote. */
    private fun asked(id: String): String =
        runBlocking {
            val session = checkNotNull(library.session(id))
            session.load()
            val file = checkNotNull(session.prepareCapture())
            file.writeText("photo")
            file.name
        }

    private fun pages(id: String) =
        runBlocking {
            val session = checkNotNull(library.session(id))
            session.load()
            session
                .draft()
                ?.pages
                .orEmpty()
                .map { it.photo }
        }

    @Test
    fun `a photo goes to the scan that the camera was opened for, whatever is newer`() {
        val first = runBlocking { library.create() }
        val photo = asked(first)
        val second = runBlocking { library.create() }

        val result = runBlocking { library.captureFinished(first, true, photo, null) }

        assertEquals(CaptureResult.Added(photo), result?.second)
        assertEquals(listOf(photo), pages(first))
        assertEquals(emptyList<String>(), pages(second))
    }

    @Test
    fun `without a saved scan the photo goes to the scan from before the library`() {
        temporary.root.resolve("files/scan").mkdirs()
        val photo = asked("scan")

        runBlocking { library.captureFinished(null, true, photo, null) }

        assertEquals(listOf(photo), pages("scan"))
    }

    @Test
    fun `a photo for a deleted scan is nothing`() {
        val id = runBlocking { library.create() }
        val photo = asked(id)
        runBlocking { library.delete(id) }

        val result = runBlocking { library.captureFinished(id, true, photo, null) }

        assertEquals(CaptureResult.Nothing, result?.second)
        assertFalse(temporary.root.resolve("files/scans/$id").exists())
    }
}
