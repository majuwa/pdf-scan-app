package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.llm.FakeTransport
import de.majuwa.android.pdfscan.llm.HttpResponse
import de.majuwa.android.pdfscan.llm.KeyCheck
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.llm.OpenRouter
import de.majuwa.android.pdfscan.llm.ReadingJob
import de.majuwa.android.pdfscan.llm.ReadingPages
import de.majuwa.android.pdfscan.llm.Refusal
import de.majuwa.android.pdfscan.llm.Region
import de.majuwa.android.pdfscan.llm.RegionCrops
import de.majuwa.android.pdfscan.llm.chooseRegions
import de.majuwa.android.pdfscan.llm.line
import de.majuwa.android.pdfscan.llm.ok
import de.majuwa.android.pdfscan.llm.page
import de.majuwa.android.pdfscan.settings.MemoryPreferences
import de.majuwa.android.pdfscan.settings.ModelSettings
import de.majuwa.android.pdfscan.settings.Models
import de.majuwa.android.pdfscan.settings.ReversingCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReadingRunTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val settings = ModelSettings(MemoryPreferences(), ReversingCipher())
    private val transport = FakeTransport { Result.success(ok("Die Vögel ziehen")) }
    private var broken = false
    private val models = mutableMapOf<String, ModelPage>()
    private val client = OpenRouter(transport)

    private val pages =
        object : ReadingPages {
            override suspend fun plan(id: String): ModelPage {
                if (broken) throw IOException()
                return models.getOrPut(id) {
                    val text = page(line("Die Vögel ziehen", 0.1, confidence = 0.3f))
                    ModelPage(id, text, emptyList(), chooseRegions(text, emptyList(), emptyList()))
                }
            }

            override suspend fun isCurrent(
                id: String,
                renderKey: String,
            ) = true

            override suspend fun crops(
                id: String,
                renderKey: String,
                regions: List<Region>,
            ) = regions.map { RegionCrops(emptyList(), emptyList()) }

            override suspend fun save(
                id: String,
                page: ModelPage,
            ): Boolean {
                models[id] = page
                return true
            }
        }

    private val run = ReadingRun(scope, settings)

    private val target = ReadingTarget("one", ReadingJob(pages, client)) { listOf("a") }

    private val other = ReadingTarget("two", ReadingJob(pages, client)) { listOf("b") }

    private val state get() = run.status.value.state

    @After
    fun stop() = scope.cancel()

    @Test
    fun `without a key nothing happens`() {
        run.start(target)
        run.consent("one")

        assertEquals(ReadingState.Idle, state)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `nothing is sent before the consent, and nothing after a refusal`() {
        settings.saveKey("sk")

        run.start(target)
        assertEquals(ReadingState.AskConsent(areas = 1, pages = 1), state)
        run.decline()
        run.consent("one")

        assertEquals(ReadingState.Idle, state)
        assertTrue(transport.requests.isEmpty())
        assertFalse(settings.consented)
    }

    @Test
    fun `after the consent it reads, and asks no more`() {
        settings.saveKey("sk")
        run.start(target)

        run.consent("one")

        assertEquals(1, (state as ReadingState.Finished).outcome.areasRead)
        assertTrue(settings.consented)
        models.clear()
        run.start(target)
        assertEquals(1, (state as ReadingState.Finished).outcome.areasRead)
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun `a removed key sends nothing although the question is open`() {
        settings.saveKey("sk")
        run.start(target)
        settings.removeKey()

        run.consent("one")

        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `a second start does nothing and a cancel ends the run`() {
        settings.saveKey("sk")
        settings.consented = true
        transport.reply = { null }
        run.start(target)
        assertTrue(state.busy)

        run.start(target)
        assertEquals(1, transport.requests.size)
        run.cancel()

        assertEquals(ReadingState.Cancelled, state)
        assertEquals(1, transport.cancelled)
    }

    @Test
    fun `a scan that cannot be read is said so`() {
        settings.saveKey("sk")
        broken = true

        run.start(target)

        assertEquals(ReadingState.Failed, state)
    }

    @Test
    fun `the settings never show the key and test it only on request`() {
        var removed = 0
        val state = SettingsState(scope, settings, client) { removed++ }
        assertFalse(state.save("two words", false, Models()))
        assertEquals(KeyState.Invalid, state.view.value.key)
        assertTrue(state.save("sk-secret", true, Models()))
        assertTrue(state.view.value.hasKey && state.view.value.strict)
        assertFalse("sk-secret" in state.view.value.toString())
        assertTrue(transport.requests.isEmpty())

        transport.reply = { Result.success(HttpResponse(401, "")) }
        state.testKey()
        assertEquals(KeyState.Tested(KeyCheck.Refused(Refusal.KEY)), state.view.value.key)

        state.removeKey()
        assertEquals(1, removed)
        assertFalse(state.view.value.hasKey)
    }

    @Test
    fun `a running reading belongs to its scan and no other can start`() {
        settings.saveKey("sk")
        settings.consented = true
        transport.reply = { null }
        run.start(target)

        run.start(other)

        assertEquals(ReadingState.Idle, run.status.value.of("two"))
        assertTrue(run.status.value.busyElsewhere("two"))
        assertFalse(run.status.value.busyElsewhere("one"))
        assertTrue(
            run.status.value
                .of("one")
                .busy,
        )
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `the answers go to the scan that was asked, whatever is shown`() {
        settings.saveKey("sk")
        run.start(target)

        run.consent("one")

        assertEquals("one", run.status.value.scanId)
        assertEquals(setOf("a"), models.keys)
    }

    @Test
    fun `the question of one scan cannot be answered in another`() {
        settings.saveKey("sk")
        run.start(target)

        run.consent("two")

        assertEquals(ReadingState.Idle, run.status.value.of("two"))
        assertTrue(run.status.value.of("one") is ReadingState.AskConsent)
        assertTrue(transport.requests.isEmpty())

        run.start(other)
        run.consent("one")

        assertTrue(transport.requests.isEmpty())
        assertEquals("two", run.status.value.scanId)
    }

    @Test
    fun `only the reading of the deleted scan is cancelled`() {
        settings.saveKey("sk")
        settings.consented = true
        transport.reply = { null }
        run.start(target)

        run.cancel("two")
        assertTrue(state.busy)
        run.cancel("one")

        assertEquals(ReadingState.Cancelled, state)
        assertEquals(1, transport.requests.size)
    }
}
