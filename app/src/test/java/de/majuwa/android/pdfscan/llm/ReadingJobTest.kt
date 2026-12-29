package de.majuwa.android.pdfscan.llm

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

private const val TEXT = "Die Vögel ziehen"

class ReadingJobTest {
    private val models = mutableMapOf<String, ModelPage>()
    private var failSave = false

    private val pages =
        object : ReadingPages {
            override suspend fun plan(id: String): ModelPage =
                models.getOrPut(id) {
                    val text = page(line(TEXT, 0.1, confidence = 0.3f))
                    ModelPage(id, text, emptyList(), chooseRegions(text, emptyList(), emptyList()))
                }

            override suspend fun isCurrent(
                id: String,
                renderKey: String,
            ) = models[id]?.renderKey == renderKey

            override suspend fun crops(
                id: String,
                renderKey: String,
                regions: List<Region>,
            ) = regions.map { RegionCrops(listOf(byteArrayOf(1)), listOf(byteArrayOf(2))) }

            override suspend fun save(
                id: String,
                page: ModelPage,
            ): Boolean {
                if (failSave && page.regions.any { it.answers.isNotEmpty() }) throw IOException()
                models[id] = page
                return true
            }
        }

    private val transport = FakeTransport { Result.success(ok(TEXT)) }

    private fun settings(strict: Boolean = false) = RunSettings("key", strict, "haiku", "sonnet", "opus")

    private fun run(
        strict: Boolean = false,
        maxCalls: Int = MAX_CALLS,
        ids: List<String> = listOf("a"),
    ): RunOutcome =
        runBlocking {
            val job = ReadingJob(pages, OpenRouter(transport) {}, maxCalls)
            job.run(job.pending(ids, strict), settings(strict)) { _, _ -> }
        }

    private fun sent() = transport.requests.map { Sent(it).model }

    /** The first readings are marked, so that the stronger models are needed. */
    private fun doubtful(sonnet: HttpResponse = ok("Die [g:Vögel] ziehen")) {
        transport.reply = {
            val response =
                when (Sent(it).model) {
                    "sonnet" -> sonnet
                    else -> ok("Die [g:Vögel] ziehen")
                }
            Result.success(response)
        }
    }

    @Test
    fun `agreeing readings need two requests and are not asked for again`() {
        val outcome = run()

        assertEquals(RunOutcome(areasRead = 1, calls = 2, cost = 0.002), outcome)
        assertEquals(listOf("haiku", "haiku"), sent())
        assertEquals(true, models.getValue("a").started)

        assertEquals(RunOutcome(), run())
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `doubt goes to the stronger models, strict privacy never to Opus`() {
        doubtful()

        run()
        assertEquals(listOf("haiku", "haiku", "sonnet", "opus"), sent())

        models.clear()
        transport.requests.clear()
        run(strict = true)

        assertEquals(listOf("haiku", "haiku", "sonnet"), sent())
        assertEquals(listOf(true, true, true), transport.requests.map { Sent(it).strict })
    }

    @Test
    fun `a model without a provider ends only its step and is reported once`() {
        doubtful(sonnet = HttpResponse(404, ""))

        val outcome = run(ids = listOf("a", "b"))

        assertEquals(setOf(Step.SONNET), outcome.unavailable)
        assertEquals(listOf("haiku", "haiku", "sonnet", "opus", "haiku", "haiku", "opus"), sent())
        assertEquals(2, outcome.areasRead)
    }

    @Test
    fun `no credit stops the run and keeps what was read`() {
        var calls = 0
        transport.reply = { Result.success(if (++calls == 2) HttpResponse(402, "") else ok(TEXT)) }

        val outcome = run(ids = listOf("a", "b"))

        assertEquals(Refusal.CREDIT, outcome.stopped)
        assertEquals(2, outcome.areasLeft)
        assertEquals(
            1,
            models
                .getValue("a")
                .regions
                .single()
                .answers.size,
        )

        transport.requests.clear()
        run(ids = listOf("a", "b"))
        // Only the missing readings: one of page a, two of page b.
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun `the limit of calls stops the run`() {
        val outcome = run(maxCalls = 3, ids = listOf("a", "b"))

        assertEquals(Refusal.LIMIT, outcome.stopped)
        assertEquals(3, outcome.calls)
        assertEquals(1, outcome.areasRead)
        // The page that was not finished is listed in the report.
        assertEquals(
            1,
            models
                .getValue("b")
                .corrected()
                .notRead.size,
        )
    }

    @Test
    fun `an answer that cannot be stored stops the run`() {
        failSave = true

        assertEquals(Refusal.SAVE, run(ids = listOf("a", "b")).stopped)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `a cancelled run goes on where it was`() {
        var calls = 0
        transport.reply = { if (++calls == 2) null else Result.success(ok(TEXT)) }
        runBlocking {
            val job = ReadingJob(pages, OpenRouter(transport) {})
            val pending = job.pending(listOf("a"), false)
            val running = launch(start = CoroutineStart.UNDISPATCHED) { job.run(pending, settings()) { _, _ -> } }
            running.cancel()
        }
        assertEquals(
            1,
            models
                .getValue("a")
                .regions
                .single()
                .answers.size,
        )
        assertEquals(1, transport.cancelled)

        transport.requests.clear()
        run()

        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `looking for work sends nothing`() {
        runBlocking { ReadingJob(pages, OpenRouter(transport)).pending(listOf("a"), false) }

        assertEquals(0, transport.requests.size)
    }
}
