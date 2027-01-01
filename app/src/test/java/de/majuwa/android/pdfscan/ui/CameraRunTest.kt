package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.camera.PhotoFailedException
import de.majuwa.android.pdfscan.draft.CaptureResult
import de.majuwa.android.pdfscan.draft.DraftStore
import de.majuwa.android.pdfscan.draft.ScanSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class CameraRunTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val session by lazy {
        ScanSession(DraftStore(temporary.root), { true }, Dispatchers.Unconfined)
            .also { runBlocking { it.load() } }
    }
    private var shown = true
    private val results = mutableListOf<Pair<CaptureResult, Boolean>>()
    private val messages = mutableListOf<Message>()

    @After
    fun stop() = scope.cancel()

    private fun run(timeout: Duration = 10.seconds) =
        CameraRun(
            scope,
            session = { session },
            owner = this,
            isShown = { shown },
            stored = { _, result, open -> results += result to open },
            report = { messages += it },
            timeout = timeout,
        )

    private fun CameraRun.settle() = runBlocking { withTimeout(10.seconds) { busy.first { !it } } }

    private fun pages() = runBlocking { session.draft() }?.pages.orEmpty()

    private fun files() =
        temporary.root
            .list()
            .orEmpty()
            .filter { it.endsWith(".jpg") }

    private val write: suspend (File) -> Unit = { it.writeText("photo") }

    @Test
    fun `a photo becomes a page and is opened`() {
        val run = run()

        run.shoot(take = write)
        run.settle()

        val photo = pages().single().photo
        assertEquals(listOf<Pair<CaptureResult, Boolean>>(CaptureResult.Added(photo) to true), results)
        assertEquals(emptyList<Message>(), messages)
    }

    @Test
    fun `a photo for a page becomes its shot`() {
        val run = run()
        run.shoot(take = write)
        run.settle()
        val page = pages().single().id

        run.shoot(page, write)
        run.settle()

        val shot =
            pages()
                .single()
                .shots
                .single()
                .photo
        assertEquals(CaptureResult.ShotAdded(page, shot) to true, results.last())
    }

    @Test
    fun `a failed photo leaves no page and no file, and is said`() {
        val run = run()

        run.shoot {
            it.writeText("half")
            throw PhotoFailedException()
        }
        run.settle()

        assertEquals(emptyList<Any>(), pages())
        assertEquals(emptyList<String>(), files())
        assertNull(runBlocking { session.draft() }?.pendingCapture)
        assertEquals(listOf<Message>(Message.CaptureFailed), messages)
    }

    @Test
    fun `a camera that does not finish in time has failed`() {
        val run = run(timeout = 50.milliseconds)

        run.shoot { awaitCancellation() }
        run.settle()

        assertEquals(emptyList<Any>(), pages())
        assertEquals(listOf<Message>(Message.CaptureFailed), messages)
    }

    @Test
    fun `a second press while the photo is taken is ignored`() {
        val run = run()
        val done = CompletableDeferred<Unit>()
        var taken = 0
        val slow: suspend (File) -> Unit = {
            taken++
            done.await()
            write(it)
        }

        run.shoot(take = slow)
        assertTrue(run.busy.value)
        run.shoot(take = slow)
        done.complete(Unit)
        run.settle()

        assertEquals(1, taken)
        assertEquals(1, pages().size)
        assertFalse(run.busy.value)
    }

    @Test
    fun `after the screen was left a photo is kept but not opened, and a failure is said all the same`() {
        val run = run()
        shown = false

        run.shoot(take = write)
        run.settle()
        run.shoot { throw PhotoFailedException() }
        run.settle()

        assertEquals(1, pages().size)
        assertEquals(listOf(false, false), results.map { it.second })
        assertEquals(listOf<Message>(Message.CaptureFailed), messages)
    }

    @Test
    fun `a cancelled capture does not keep the lock`() {
        val run = run()
        run.shoot { awaitCancellation() }

        scope.cancel()

        assertTrue(runBlocking { session.prepareCapture(this@CameraRunTest) } != null)
    }
}
