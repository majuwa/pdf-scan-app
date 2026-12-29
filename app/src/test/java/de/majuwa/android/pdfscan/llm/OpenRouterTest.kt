package de.majuwa.android.pdfscan.llm

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val KEY = "sk-or-secret"

class OpenRouterTest {
    private val waits = mutableListOf<Duration>()
    private val stored = mutableListOf<Answer>()
    private val budget = CallBudget(40)

    private fun complete(
        transport: FakeTransport,
        step: Step = Step.FIRST,
        timeout: Duration = 5.seconds,
    ): Refusal? =
        runBlocking {
            val body = requestBody("model", step, 10, listOf(byteArrayOf(1), byteArrayOf(2)), false)
            OpenRouter(transport, timeout) { waits += it }.complete(KEY, body, step, "model", budget) { stored += it }
        }

    @Test
    fun `an answer is stored with its cost`() {
        val transport = answers(ok("Ein Wort"))

        assertNull(complete(transport))

        assertEquals(listOf(Answer(Step.FIRST, "model", "Ein Wort", "stop", 0.001)), stored)
        val request = transport.requests.single()
        assertEquals("https://openrouter.ai/api/v1/chat/completions", request.url)
        assertEquals("Bearer $KEY", request.headers["Authorization"])
    }

    @Test
    fun `the request denies data collection and sends the prompt with both pictures`() {
        val transport = answers(ok("x"), ok("x"))

        complete(transport)
        complete(transport, Step.SONNET)

        val (first, second) = transport.requests.map(::Sent)
        assertEquals(
            "deny",
            first.json
                .getValue("provider")
                .jsonObject
                .getValue("data_collection")
                .jsonPrimitive.content,
        )
        assertFalse(first.strict)
        assertEquals(2, first.images)
        assertEquals(
            "false",
            first.json
                .getValue("reasoning")
                .jsonObject
                .getValue("enabled")
                .jsonPrimitive.content,
        )
        assertEquals(
            "low",
            second.json
                .getValue("reasoning")
                .jsonObject
                .getValue("effort")
                .jsonPrimitive.content,
        )
    }

    @Test
    fun `the prompt is the one of the brief, word for word`() {
        val brief = java.io.File("../docs/scan-restoration-brief.md").readText()

        assertEquals(brief.substringAfter("### Prompt that worked\n```text\n").substringBefore("\n```"), PROMPT)
    }

    @Test
    fun `a busy service is asked three more times, waiting as told but at most a minute`() {
        val busy = HttpResponse(429, "", retryAfterSeconds = 600)
        val transport = answers(busy, HttpResponse(408, ""), HttpResponse(529, ""), ok("x"))

        assertNull(complete(transport))

        assertEquals(listOf(60.seconds, 4.seconds, 8.seconds), waits)
        assertEquals(4, budget.used)
    }

    @Test
    fun `the retries end`() {
        val transport = FakeTransport { Result.success(HttpResponse(503, "")) }

        assertEquals(Refusal.NO_MODEL, complete(transport))
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun `what may have been billed is not sent again`() {
        listOf(502, 524, 500).forEach { status ->
            val transport = answers(HttpResponse(status, ""))

            assertEquals(Refusal.FAILED, complete(transport))
        }
        val timeout = FakeTransport { Result.failure(RequestSentException()) }
        assertEquals(Refusal.FAILED, complete(timeout))
        assertEquals(1, timeout.requests.size)
        assertEquals(Refusal.OFFLINE, complete(FakeTransport { Result.failure(IOException()) }))
    }

    @Test
    fun `a call that never ends is given up and cancelled`() {
        val transport = FakeTransport { null }

        assertEquals(Refusal.FAILED, complete(transport, timeout = 20.milliseconds))
        assertEquals(1, transport.cancelled)
    }

    @Test
    fun `refusals are told apart`() {
        val expected =
            mapOf(
                401 to Refusal.KEY,
                403 to Refusal.KEY,
                402 to Refusal.CREDIT,
                404 to Refusal.NO_MODEL,
                400 to Refusal.REJECTED,
                413 to Refusal.REJECTED,
                422 to Refusal.REJECTED,
            )

        expected.forEach { (status, refusal) ->
            assertEquals(refusal, complete(answers(HttpResponse(status, ""))))
        }
        assertEquals(emptyList<Answer>(), stored)
    }

    @Test
    fun `an error in a successful response is an error`() {
        assertEquals(Refusal.CREDIT, complete(answers(HttpResponse(200, """{"error":{"code":402}}"""))))
        val inChoice = """{"choices":[{"error":{"message":"x"},"finish_reason":"error"}]}"""
        assertEquals(Refusal.FAILED, complete(answers(HttpResponse(200, inChoice))))
        assertEquals(Refusal.FAILED, complete(answers(HttpResponse(200, "<html>"))))
        assertEquals(emptyList<Answer>(), stored)
    }

    @Test
    fun `a truncated or empty answer is stored too`() {
        assertNull(complete(answers(HttpResponse(200, completion("", "length", 0.5)))))

        assertEquals("length", stored.single().finishReason)
        assertEquals(0.5, stored.single().cost, 0.0)
        assertFalse(usable(stored.single(), emptyList()))
    }

    @Test
    fun `the budget ends the requests`() {
        budget.left = 1
        val transport = FakeTransport { Result.success(HttpResponse(429, "")) }

        assertEquals(Refusal.LIMIT, complete(transport))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `an answer that arrived is stored although the caller is cancelled`() {
        var finish: ((Result<HttpResponse>) -> Unit)? = null
        val transport =
            HttpTransport { _, done ->
                finish = done
                HttpCall {}
            }
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    OpenRouter(transport).complete(KEY, ByteArray(0), Step.FIRST, "m", budget) { stored += it }
                    awaitCancellation()
                }
            checkNotNull(finish)(Result.success(ok("bezahlt")))
            job.cancel()
            launch(Dispatchers.Default) {}
        }

        assertEquals("bezahlt", stored.single().content)
    }

    @Test
    fun `cancelling ends the call in flight`() {
        val transport = FakeTransport { null }
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    OpenRouter(transport).complete(KEY, ByteArray(0), Step.FIRST, "m", budget) { stored += it }
                }
            job.cancel()
        }

        assertEquals(1, transport.cancelled)
    }

    @Test
    fun `the key is tested without sending anything else`() {
        val transport =
            answers(HttpResponse(200, """{"data":{"usage":1.5,"limit_remaining":null}}"""), HttpResponse(401, ""))
        val client = OpenRouter(transport)

        assertEquals(KeyCheck.Valid(KeyInfo(1.5, null)), runBlocking { client.check(KEY) })
        assertEquals(KeyCheck.Refused(Refusal.KEY), runBlocking { client.check(KEY) })

        assertNull(transport.requests.first().body)
        assertEquals("https://openrouter.ai/api/v1/key", transport.requests.first().url)
    }
}
