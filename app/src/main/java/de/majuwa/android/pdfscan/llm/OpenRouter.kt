package de.majuwa.android.pdfscan.llm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal const val BASE_URL = "https://openrouter.ai/api/v1"
private const val MAX_RETRIES = 3
private const val MAX_WAIT_SECONDS = 60L
private const val FIRST_WAIT_SECONDS = 2L
private const val OK = 200

/** Why a request brought no answer. */
enum class Refusal {
    /** 401 or 403: the key is wrong or not allowed. */
    KEY,

    /** 403 from moderation: the service refuses this content. */
    FLAGGED,

    /** The page looks different by now, so nothing is sent for it. */
    CHANGED,

    /** 402: no credit left. */
    CREDIT,

    /** The service could not be reached. */
    OFFLINE,

    /** Still too busy after the retries. */
    BUSY,

    /** 404 or 503: the model has no provider under these settings. */
    NO_MODEL,

    /** 400, 413 or 422: the service refuses this request. */
    REJECTED,

    /** No usable answer in time; it may have been billed, so it is not asked for again. */
    FAILED,

    /** The run used all its requests. */
    LIMIT,

    /** An answer could not be stored. */
    SAVE,
}

/** The requests that one run may still send, retries included. */
class CallBudget(
    var left: Int,
) {
    var used = 0
        private set

    fun take(): Boolean {
        if (left <= 0) return false
        left--
        used++
        return true
    }
}

/** What the service says about a key, in USD; [remaining] is null without a limit. */
data class KeyInfo(
    val usage: Double,
    val remaining: Double?,
)

sealed interface KeyCheck {
    data class Valid(
        val info: KeyInfo,
    ) : KeyCheck

    data class Refused(
        val reason: Refusal,
    ) : KeyCheck
}

/** What one attempt brought. */
private sealed interface Attempt {
    data class Done(
        val refusal: Refusal?,
    ) : Attempt

    data class Again(
        val retryAfterSeconds: Long?,
        val exhausted: Refusal,
    ) : Attempt
}

/** The two requests of the app to OpenRouter. */
class OpenRouter(
    private val transport: HttpTransport,
    /** A limit for the whole answer: the read timeout of the transport starts again with every byte. */
    private val totalTimeout: Duration = 5.minutes,
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) {
    /**
     * Asks for one chat completion. Returns null after [store] got the answer, else why there is
     * none. An answer that arrived is stored also when the caller is cancelled by then.
     */
    suspend fun complete(
        key: String,
        body: ByteArray,
        step: Step,
        model: String,
        budget: CallBudget,
        /** Asked before every request, also before a retry. */
        wanted: suspend () -> Boolean = { true },
        store: suspend (Answer) -> Unit,
    ): Refusal? {
        val request = HttpRequest("$BASE_URL/chat/completions", headers(key), body)
        var retries = 0
        while (true) {
            if (!wanted()) return Refusal.CHANGED
            if (!budget.take()) return Refusal.LIMIT
            val attempt = attempt(request) { handle(it, step, model, store) }
            if (attempt is Attempt.Done) return attempt.refusal
            val again = attempt as Attempt.Again
            if (retries == MAX_RETRIES) return again.exhausted
            val seconds = again.retryAfterSeconds ?: (FIRST_WAIT_SECONDS shl retries)
            wait(seconds.coerceIn(0, MAX_WAIT_SECONDS).seconds)
            retries++
        }
    }

    /** Asks whether the key works. It sends the key and nothing else. */
    suspend fun check(key: String): KeyCheck {
        var info: KeyInfo? = null
        val attempt =
            attempt(HttpRequest("$BASE_URL/key", headers(key))) { response ->
                val data = parse(response.body)?.get("data") as? JsonObject
                info =
                    data?.takeIf { response.status == OK }?.let {
                        KeyInfo(it.number("usage") ?: 0.0, it.number("limit_remaining"))
                    }
                Attempt.Done(if (info != null) null else refusal(response.status))
            }
        val refused = (attempt as? Attempt.Done)?.refusal ?: Refusal.BUSY
        return info?.let { KeyCheck.Valid(it) } ?: KeyCheck.Refused(refused)
    }

    private fun headers(key: String) =
        mapOf(
            "Authorization" to "Bearer $key",
            "Content-Type" to "application/json",
            "Accept" to "application/json",
        )

    /** Sends once and passes the response to [handle], which runs also after a cancel. */
    private suspend fun attempt(
        request: HttpRequest,
        handle: suspend (HttpResponse) -> Attempt,
    ): Attempt {
        val result = CompletableDeferred<Result<HttpResponse>>()
        val call = transport.start(request) { result.complete(it) }
        var handled: Attempt? = null
        try {
            withTimeoutOrNull(totalTimeout) { result.await() }
        } finally {
            if (result.isCompleted) {
                withContext(NonCancellable) { handled = outcome(result.await(), handle) }
            } else {
                call.cancel()
            }
        }
        return handled ?: Attempt.Done(Refusal.FAILED)
    }

    private suspend fun outcome(
        result: Result<HttpResponse>,
        handle: suspend (HttpResponse) -> Attempt,
    ): Attempt {
        val response = result.getOrNull()
        if (response != null) return handle(response)
        val sent = result.exceptionOrNull() is RequestSentException
        return Attempt.Done(if (sent) Refusal.FAILED else Refusal.OFFLINE)
    }

    private suspend fun handle(
        response: HttpResponse,
        step: Step,
        model: String,
        store: suspend (Answer) -> Unit,
    ): Attempt =
        when (response.status) {
            OK -> received(response.body, step, model, store)
            408, 429, 529 -> Attempt.Again(response.retryAfterSeconds, Refusal.BUSY)
            503 -> Attempt.Again(response.retryAfterSeconds, Refusal.NO_MODEL)
            else -> Attempt.Done(refusal(response.status, parse(response.body)?.get("error") as? JsonObject))
        }

    /** Stores the answer in a successful response, which can also be an error. */
    private suspend fun received(
        body: String,
        step: Step,
        model: String,
        store: suspend (Answer) -> Unit,
    ): Attempt {
        val root = parse(body)
        val choice = (root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        val error = root?.get("error") as? JsonObject ?: choice?.get("error") as? JsonObject
        val finishReason = choice?.text("finish_reason")
        // An error is one also without an error object.
        val failed = error != null || choice == null || finishReason == FAILED_ANSWER
        val answer =
            Answer(
                step = step,
                model = model,
                content = (choice?.get("message") as? JsonObject)?.text("content").orEmpty(),
                finishReason = if (failed) FAILED_ANSWER else finishReason,
                cost = (root?.get("usage") as? JsonObject)?.number("cost") ?: 0.0,
            )
        // An error can be billed too: its cost and what arrived are kept.
        val worthKeeping = !failed || answer.cost > 0 || answer.content.isNotEmpty()
        return try {
            if (worthKeeping) store(answer)
            Attempt.Done(if (failed) refusalIn(error) else null)
        } catch (ignored: IOException) {
            Attempt.Done(Refusal.SAVE)
        }
    }
}

private fun refusalIn(error: JsonObject?): Refusal {
    val code = (error?.get("code") as? JsonPrimitive)?.intOrNull
    return if (code == null) Refusal.FAILED else refusal(code, error)
}

private fun refusal(
    status: Int,
    error: JsonObject? = null,
): Refusal {
    val metadata = error?.get("metadata") as? JsonObject
    val moderated = metadata != null && ("reasons" in metadata || "flagged_input" in metadata)
    return when (status) {
        403 -> if (moderated) Refusal.FLAGGED else Refusal.KEY
        401 -> Refusal.KEY
        402 -> Refusal.CREDIT
        404, 503 -> Refusal.NO_MODEL
        400, 413, 422 -> Refusal.REJECTED
        408, 429, 529 -> Refusal.BUSY
        else -> Refusal.FAILED
    }
}

private fun parse(body: String): JsonObject? =
    try {
        Json.parseToJsonElement(body.trim()) as? JsonObject
    } catch (ignored: IllegalArgumentException) {
        null
    }

private fun JsonObject.number(name: String): Double? = (this[name] as? JsonPrimitive)?.doubleOrNull

private fun JsonObject.text(name: String): String? {
    val element: JsonElement? = this[name]
    return (element as? JsonPrimitive)?.contentOrNull
}
