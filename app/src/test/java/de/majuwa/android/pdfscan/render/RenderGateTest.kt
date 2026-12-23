package de.majuwa.android.pdfscan.render

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RenderGateTest {
    @Test
    fun waitingForTheTurnEndsAfterTheLimit() =
        runBlocking {
            val gate = RenderGate(20.milliseconds)
            val release = CompletableDeferred<Unit>()
            val first = launch { gate.run { release.await() } }
            yield()

            assertThrows(RenderBusyException::class.java) { runBlocking { gate.run { } } }

            release.complete(Unit)
            first.join()
            assertEquals(1, gate.run { 1 })
        }

    @Test
    fun aCancelledBlockFreesTheGate() =
        runBlocking {
            val gate = RenderGate(1.seconds)
            val first = launch { gate.run { CompletableDeferred<Unit>().await() } }
            yield()

            first.cancel()
            first.join()

            assertEquals(2, gate.run { 2 })
        }
}
