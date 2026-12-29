package de.majuwa.android.pdfscan.llm

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class UrlTransportTest {
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    private val requests = mutableListOf<String>()
    private val open = mutableListOf<Socket>()

    @After
    fun close() {
        open.forEach { it.close() }
        server.close()
    }

    /** Answers every connection with [response]; with null it never answers. */
    private fun serve(response: String?) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                open += socket
                synchronized(requests) { requests += readHead(socket.getInputStream()) }
                if (response != null) {
                    socket.getOutputStream().write(response.toByteArray())
                    socket.close()
                }
            }
        }
    }

    private fun readHead(input: InputStream): String {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0) break
            head.append(next.toChar())
        }
        val length =
            Regex("(?i)content-length: (\\d+)")
                .find(head)
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: 0
        return head.toString() + input.readNBytes(length).decodeToString()
    }

    private fun send(
        transport: UrlTransport = UrlTransport(),
        body: ByteArray? = "{}".toByteArray(),
    ): Result<HttpResponse> {
        var result: Result<HttpResponse>? = null
        val done = CountDownLatch(1)
        val url = "http://127.0.0.1:${server.localPort}/x"
        transport.start(HttpRequest(url, mapOf("Authorization" to "Bearer k"), body)) {
            result = it
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return checkNotNull(result)
    }

    private fun reply(
        status: String,
        headers: String,
        body: String,
    ) = "HTTP/1.1 $status\r\n${headers}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    @Test
    fun `it posts the body with the headers and reads the answer`() {
        serve(reply("200 OK", "", "done"))

        val response = send().getOrThrow()

        assertEquals(200, response.status)
        assertEquals("done", response.body)
        assertTrue(requests.single().startsWith("POST /x"))
        assertTrue("Authorization: Bearer k" in requests.single())
        assertTrue(requests.single().endsWith("{}"))
    }

    @Test
    fun `an error status comes with its wait and no redirect is followed`() {
        serve(reply("429 Too Many", "Retry-After: 7\r\n", "slow"))
        assertEquals(7L, send().getOrThrow().retryAfterSeconds)

        close()
        val other = UrlTransportTest()
        other.serve(other.reply("307 Temporary", "Location: http://127.0.0.1:1/y\r\n", ""))
        assertEquals(307, other.send().getOrThrow().status)
        assertEquals(1, other.requests.size)
        other.close()
    }

    @Test
    fun `no answer in time and too large an answer fail without a detail of the request`() {
        serve(null)
        val timeout = send(UrlTransport(readTimeout = 100.milliseconds)).exceptionOrNull()
        assertTrue(timeout is RequestSentException)

        val other = UrlTransportTest()
        other.serve(other.reply("200 OK", "", "x".repeat(100)))
        val large = other.send(UrlTransport(maxResponseBytes = 10)).exceptionOrNull()
        other.close()

        assertFalse("Bearer" in large?.message.orEmpty())
        assertTrue(large != null)
    }

    @Test
    fun `a cancelled call ends`() {
        serve(null)
        val done = CountDownLatch(1)
        val url = "http://127.0.0.1:${server.localPort}/x"
        val call = UrlTransport(readTimeout = 5.seconds).start(HttpRequest(url, emptyMap())) { done.countDown() }
        Thread.sleep(200)

        call.cancel()

        assertTrue(done.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a cancel while connecting uploads nothing`() {
        serve(null)
        var call: HttpCall? = null
        val started = CountDownLatch(1)
        val done = CountDownLatch(1)
        val transport =
            UrlTransport(connected = {
                assertTrue(started.await(10, TimeUnit.SECONDS))
                call?.cancel()
            })
        val url = "http://127.0.0.1:${server.localPort}/x"
        var failure: Throwable? = null
        call =
            transport.start(HttpRequest(url, emptyMap(), "SECRET-PAGE".toByteArray())) {
                failure = it.exceptionOrNull()
                done.countDown()
            }
        started.countDown()

        assertTrue(done.await(10, TimeUnit.SECONDS))
        Thread.sleep(200)

        assertFalse(failure is RequestSentException)
        assertFalse(synchronized(requests) { requests.any { "SECRET-PAGE" in it } })
    }

    @Test
    fun `a connection lost after the body was sent is told from one that never stood`() {
        serve("")
        assertTrue(send().exceptionOrNull() is RequestSentException)

        close()
        val refused = send().exceptionOrNull()
        assertTrue(refused != null && refused !is RequestSentException)
    }
}
