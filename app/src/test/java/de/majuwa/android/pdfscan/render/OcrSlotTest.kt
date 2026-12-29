package de.majuwa.android.pdfscan.render

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

class OcrSlotTest {
    private val slot = OcrSlot(waitTimeout = 50.milliseconds, runTimeout = 50.milliseconds)
    private var released = 0

    /** A task that ends only when the test says so. */
    private var end: ((Result<String>) -> Unit)? = null

    private suspend fun runHanging() = slot.run<String>({ released++ }) { end = it }

    @Test
    fun `a result is returned and the input released once`() {
        val result = runBlocking { slot.run<String>({ released++ }) { it(Result.success("words")) } }

        assertEquals("words", result)
        assertEquals(1, released)
    }

    @Test
    fun `a failed task becomes an OcrException with its cause`() {
        val cause = IllegalStateException("model")

        val failure =
            assertThrows(OcrException::class.java) {
                runBlocking { slot.run<String>({ released++ }) { it(Result.failure(cause)) } }
            }

        assertEquals(cause.message, failure.cause?.message)
        assertEquals(1, released)
    }

    @Test
    fun `after a timeout the input stays with the task until it ends`() =
        runBlocking {
            assertThrows(OcrException::class.java) { runBlocking { runHanging() } }
            assertEquals(0, released)
            assertThrows(OcrException::class.java) { runBlocking { slot.awaitIdle() } }

            end!!(Result.success("late"))

            assertEquals(1, released)
            slot.awaitIdle()
        }

    @Test
    fun `nothing else starts while an abandoned task runs`() {
        assertThrows(OcrException::class.java) { runBlocking { runHanging() } }
        var started = false

        assertThrows(OcrException::class.java) {
            runBlocking { slot.run<String>({ released++ }) { started = true } }
        }

        assertEquals(false, started)
        // Only the input of the refused task.
        assertEquals(1, released)
    }

    @Test
    fun `a cancel leaves the input with the running task`() =
        runBlocking {
            val slot = OcrSlot()
            val job = launch(start = CoroutineStart.UNDISPATCHED) { slot.run<String>({ released++ }) { end = it } }

            job.cancelAndJoin()

            assertEquals(0, released)
            end!!(Result.success("late"))
            assertEquals(1, released)
            slot.awaitIdle()
        }

    @Test
    fun `any runtime exception at the start becomes an OcrException and frees the slot`() =
        runBlocking {
            val cause = NullPointerException("registrar")

            val failure =
                assertThrows(OcrException::class.java) {
                    runBlocking { slot.run<String>({ released++ }) { throw cause } }
                }

            assertEquals(cause.message, failure.cause?.message)
            assertEquals(1, released)
            slot.awaitIdle()
        }

    @Test
    fun `a task that ends and then throws releases its input once`() =
        runBlocking {
            assertThrows(OcrException::class.java) {
                runBlocking {
                    slot.run<String>({ released++ }) {
                        it(Result.success("words"))
                        error("after the end")
                    }
                }
            }

            assertEquals(1, released)
            slot.awaitIdle()
        }

    @Test
    fun `a brief wait goes on although an abandoned task still runs`() =
        runBlocking {
            val slot =
                OcrSlot(waitTimeout = 50.milliseconds, runTimeout = 50.milliseconds, briefTimeout = 20.milliseconds)
            assertThrows(OcrException::class.java) {
                runBlocking { slot.run<String>({ released++ }) { end = it } }
            }

            slot.waitBriefly()

            assertEquals(0, released)
            // The brief wait did not take the slot.
            end!!(Result.success("late"))
            slot.awaitIdle()
        }

    @Test
    fun `a task that cannot start releases its input and the slot`() =
        runBlocking {
            assertThrows(IOException::class.java) {
                runBlocking { slot.run<String>({ released++ }) { throw OcrException("no start") } }
            }

            assertEquals(1, released)
            slot.awaitIdle()
        }
}
