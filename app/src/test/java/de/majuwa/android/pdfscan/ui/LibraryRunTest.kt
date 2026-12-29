package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.ScanLibrary
import de.majuwa.android.pdfscan.draft.ScanSession
import de.majuwa.android.pdfscan.draft.ScanState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.coroutines.CoroutineContext

/** Runs at once, or, while [held], keeps what is to run until [release]. */
private class HeldDispatcher : CoroutineDispatcher() {
    var held = false
    private val waiting = mutableListOf<Runnable>()

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        if (held) waiting += block else block.run()
    }

    fun release() {
        held = false
        waiting.toList().also { waiting.clear() }.forEach(Runnable::run)
    }
}

/** One activity: what it shows and what it was told. */
private class Activity(
    scope: CoroutineScope,
    library: ScanLibrary,
) {
    var screen: Screen = Screen.Pages
    val messages = mutableListOf<Message>()
    val cancelled = mutableListOf<String>()
    var remembered: String? = null
    val run =
        LibraryRun(
            scope,
            library,
            shown = { screen },
            show = { screen = it },
            report = { messages += it },
            cancelReading = { cancelled += it },
            remember = { remembered = it },
        )

    val id get() = run.current.value?.id
}

class LibraryRunTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val lane = HeldDispatcher()

    private val library by lazy {
        ScanLibrary(
            temporary.root,
            newSession = { ScanSession(it, isPhoto = { true }, lane = Dispatchers.Unconfined) },
            lane = lane,
        )
    }

    @After
    fun stop() = scope.cancel()

    private fun activity(saved: String? = null) = Activity(scope, library).also { it.run.restore(saved) }

    private fun Activity.name(name: String) =
        runBlocking {
            run.current.value
                ?.session
                ?.edit { it.copy(name = name) }
        }

    @Test
    fun `it starts with a scan and remembers it`() {
        val activity = activity()

        assertEquals(activity.id, activity.remembered)
        assertEquals(ScanState.Ready::class, activity.run.scan.value::class)
        assertEquals(Screen.Pages, activity.screen)
    }

    @Test
    fun `a new scan is opened and another one can be opened again`() {
        val activity = activity()
        activity.name("first")
        val first = checkNotNull(activity.id)

        activity.screen = Screen.Library
        activity.run.newScan()
        assertEquals(Screen.Pages, activity.screen)
        assertNotEquals(first, activity.id)
        activity.screen = Screen.Library
        activity.run.open(first)

        assertEquals(first, activity.id)
        assertEquals("first", (activity.run.scan.value as ScanState.Ready).draft.name)
        assertEquals(Screen.Pages, activity.screen)
        assertEquals(first, activity(activity.remembered).id)
    }

    @Test
    fun `deleting stops the reading of that scan and leaves the list shown`() {
        val activity = activity()
        val id = checkNotNull(activity.id)
        activity.screen = Screen.Library

        activity.run.delete(id)

        assertEquals(listOf(id), activity.cancelled)
        assertEquals(ScanState.Deleted, activity.run.scan.value)
        assertEquals(emptyList<Any>(), activity.run.scans.value)
        assertEquals(Screen.Library, activity.screen)
        assertEquals(emptyList<Message>(), activity.messages)
    }

    @Test
    fun `a delete through another activity shows the list and says so`() {
        val first = activity()
        first.name("x")
        val second = activity(first.id)
        second.screen = Screen.Report

        first.screen = Screen.Library
        first.run.delete(checkNotNull(first.id))

        assertEquals(Screen.Library, second.screen)
        assertEquals(listOf<Message>(Message.ScanDeleted), second.messages)
    }

    @Test
    fun `a scan that is gone is not opened`() {
        val activity = activity()
        val open = activity.id
        activity.screen = Screen.Library

        activity.run.open("scan-none")

        assertEquals(open, activity.id)
        assertEquals(Screen.Library, activity.screen)
        assertEquals(listOf<Message>(Message.ScanDeleted), activity.messages)
    }

    @Test
    fun `a saved scan that is gone gives way to the start scan`() {
        val activity = activity("scan-none")

        assertNotEquals("scan-none", activity.id)
        assertNull(activity.messages.firstOrNull())
    }

    @Test
    fun `a scan that is deleted while it is being opened is not shown`() {
        val first = activity()
        first.name("x")
        val id = checkNotNull(first.id)
        val second = activity()
        second.run.newScan()
        second.screen = Screen.Library

        lane.held = true
        second.run.open(id)
        runBlocking { checkNotNull(library.session(id)).deleteAll(temporary.newFolder().resolve("trash")) }
        lane.release()

        assertEquals(Screen.Library, second.screen)
        assertEquals(listOf<Message>(Message.ScanDeleted), second.messages)
    }
}
