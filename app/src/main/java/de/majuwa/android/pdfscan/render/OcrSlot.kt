package de.majuwa.android.pdfscan.render

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The text of a page could not be recognised. */
class OcrException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

private const val BUSY = "The recognition of an earlier page does not end"

/**
 * Lets one task run at a time that cannot be cancelled. The slot stays taken, and the input stays
 * in use, until the task itself reports its end, also when nobody waits for the result any more.
 */
class OcrSlot(
    private val waitTimeout: Duration = 60.seconds,
    private val runTimeout: Duration = 60.seconds,
    private val briefTimeout: Duration = 5.seconds,
) {
    private val mutex = Mutex()

    /** Returns once no task runs. Throws [OcrException] when the running one does not end in time. */
    suspend fun awaitIdle() {
        if (!lock(waitTimeout)) throw OcrException(BUSY)
        mutex.unlock()
    }

    /** Returns once no task runs, or after [briefTimeout] although one still does. */
    suspend fun waitBriefly() {
        if (lock(briefTimeout)) mutex.unlock()
    }

    /**
     * Calls [start], which begins the task and passes its end to the callback.
     * [release] frees the input and runs exactly once: after the task ended, or right away when
     * it never started. Throws [OcrException] when the task cannot start, fails or takes too long.
     */
    suspend fun <T> run(
        release: () -> Unit,
        start: (done: (Result<T>) -> Unit) -> Unit,
    ): T {
        val result = CompletableDeferred<Result<T>>()
        val ended = AtomicBoolean()
        var started = false
        var locked = false

        fun end() {
            if (ended.compareAndSet(false, true)) {
                release()
                if (locked) mutex.unlock()
            }
        }
        try {
            if (!lock(waitTimeout)) throw OcrException(BUSY)
            locked = true
            begin(start) { outcome ->
                end()
                result.complete(outcome)
            }
            started = true
        } finally {
            if (!started) end()
        }
        return await(result)
    }

    /** Calls [start] and turns a failure of it into an [OcrException]; errors of the virtual machine stay. */
    private fun <T> begin(
        start: (done: (Result<T>) -> Unit) -> Unit,
        done: (Result<T>) -> Unit,
    ) {
        runCatching { start(done) }.onFailure {
            throw if (it is RuntimeException) OcrException("Recognition could not start", it) else it
        }
    }

    private suspend fun <T> await(result: Deferred<Result<T>>): T {
        val outcome =
            withTimeoutOrNull(runTimeout) { result.await() } ?: throw OcrException("Recognition took too long")
        return outcome.getOrElse { throw OcrException("Recognition failed", it) }
    }

    /** Takes the lock and says whether that worked within [timeout]. */
    private suspend fun lock(timeout: Duration): Boolean {
        // The timeout can fire just after the lock was taken, so the flag decides, not the result.
        var locked = false
        var waiting = true
        try {
            withTimeoutOrNull(timeout) {
                mutex.lock()
                locked = true
            }
            waiting = false
        } finally {
            // Cancelled: give a lock back that was already taken.
            if (waiting && locked) mutex.unlock()
        }
        return locked
    }
}
