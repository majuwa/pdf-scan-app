package de.majuwa.android.pdfscan.ui

import android.content.ActivityNotFoundException
import de.majuwa.android.pdfscan.draft.DraftStore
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
}
