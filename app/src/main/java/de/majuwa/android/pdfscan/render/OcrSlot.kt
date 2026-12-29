package de.majuwa.android.pdfscan.render

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The text of a page could not be recognised. */
class OcrException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Lets one task run at a time that cannot be cancelled. The slot stays taken, and the input stays
 * in use, until the task itself reports its end, also when nobody waits for the result any more.
 */
class OcrSlot(
    private val waitTimeout: Duration = 60.seconds,
    private val runTimeout: Duration = 60.seconds,
) {
    private val mutex = Mutex()

    /** Returns once no task runs. Throws [OcrException] when the running one does not end in time. */
    suspend fun awaitIdle() {
        lock()
        mutex.unlock()
    }

    /**
     * Calls [start], which begins the task and passes its end to the callback, exactly once.
     * [release] frees the input and runs exactly once: after the task ended, or right away when
     * it never started. Throws [OcrException] when the task fails or takes too long.
     */
    suspend fun <T> run(
        release: () -> Unit,
        start: (done: (Result<T>) -> Unit) -> Unit,
    ): T {
        val result = CompletableDeferred<Result<T>>()
        var started = false
        var locked = false
        try {
            lock()
            locked = true
            start { outcome ->
                release()
                mutex.unlock()
                result.complete(outcome)
            }
            started = true
        } finally {
            if (!started) {
                release()
                if (locked) mutex.unlock()
            }
        }
        val outcome = withTimeoutOrNull(runTimeout) { result.await() }
        if (outcome == null) throw OcrException("Recognition took too long")
        return outcome.getOrElse { throw OcrException("Recognition failed", it) }
    }

    private suspend fun lock() {
        // The timeout can fire just after the lock was taken, so the flag decides, not the result.
        var locked = false
        var waiting = true
        try {
            withTimeoutOrNull(waitTimeout) {
                mutex.lock()
                locked = true
            }
            waiting = false
        } finally {
            // Cancelled: give a lock back that was already taken.
            if (waiting && locked) mutex.unlock()
        }
        if (!locked) throw OcrException("The recognition of an earlier page does not end")
    }
}
