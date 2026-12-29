package de.majuwa.android.pdfscan.render

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Another page did not finish in time. */
class RenderBusyException : IllegalStateException("The renderer is busy")

private const val BUSY_ATTEMPTS = 10

/**
 * Runs [block] again while the renderer is busy, [attempts] times in all: a page with several shots
 * takes long, so that a queue of them can outlast one wait.
 */
suspend fun <T> retryWhenBusy(
    attempts: Int = BUSY_ATTEMPTS,
    block: suspend () -> T,
): T {
    repeat(attempts - 1) {
        try {
            return block()
        } catch (ignored: RenderBusyException) {
            // Waited for the turn once already, so no further pause is needed.
        }
    }
    return block()
}

/** Lets one block run at a time. Waiting for the turn ends after [timeout]; the block itself has no limit. */
class RenderGate(
    private val timeout: Duration = 60.seconds,
) {
    private val mutex = Mutex()

    suspend fun <T> run(block: suspend () -> T): T {
        // The timeout can fire just after the lock was taken, so the flag decides, not the result.
        var locked = false
        try {
            withTimeoutOrNull(timeout) {
                mutex.lock()
                locked = true
            }
            if (!locked) throw RenderBusyException()
            return block()
        } finally {
            if (locked) mutex.unlock()
        }
    }
}
