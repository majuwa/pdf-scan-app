package de.majuwa.android.pdfscan.llm

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
private const val FIRST_ERROR_STATUS = 400
private const val CHUNK_BYTES = 16 * 1024

/** [HttpTransport] on [HttpURLConnection], one thread per call. */
class UrlTransport(
    private val connectTimeout: Duration = 30.seconds,
    private val readTimeout: Duration = 180.seconds,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
    /** Runs once the connection for a body stands, before any of it is written. */
    private val connected: () -> Unit = {},
) : HttpTransport {
    override fun start(
        request: HttpRequest,
        done: (Result<HttpResponse>) -> Unit,
    ): HttpCall {
        val call = Call()
        thread(
            isDaemon = true,
            name = "llm-request",
        ) { done(runCatching { call.send(request) }.recoverCatching(::safe)) }
        return call
    }

    /** Only exceptions without a message of their own: a message could quote a header. */
    private fun safe(failure: Throwable): HttpResponse =
        throw when (failure) {
            is RequestSentException -> failure
            is IOException, is IllegalArgumentException, is SecurityException -> IOException("The request failed")
            else -> failure
        }

    private inner class Call : HttpCall {
        private val cancelled = AtomicBoolean()

        @Volatile
        private var connection: HttpURLConnection? = null

        override fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            val open = connection ?: return
            // Closing a connection writes to the network, which the main thread must not do.
            thread(isDaemon = true, name = "llm-cancel") { open.disconnect() }
        }

        /** Set once the service may have the whole request. */
        private var sent = false

        fun send(request: HttpRequest): HttpResponse {
            val open = URI.create(request.url).toURL().openConnection() as HttpURLConnection
            connection = open
            try {
                configure(open, request)
                return exchange(open, request.body)
            } catch (failure: IOException) {
                if (sent) throw RequestSentException()
                throw failure
            } finally {
                open.disconnect()
            }
        }

        private fun exchange(
            open: HttpURLConnection,
            body: ByteArray?,
        ): HttpResponse {
            checkCancelled()
            // A request without a body is free, so its failure never counts as sent.
            body?.let { upload(open, it) }
            val status = open.responseCode
            val stream = if (status >= FIRST_ERROR_STATUS) open.errorStream else open.inputStream
            val text = stream?.use(::readLimited).orEmpty()
            return HttpResponse(status, text, open.getHeaderField("Retry-After")?.trim()?.toLongOrNull())
        }

        private fun upload(
            open: HttpURLConnection,
            body: ByteArray,
        ) {
            open.outputStream.use { output ->
                connected()
                for (start in body.indices step CHUNK_BYTES) {
                    // Again after connecting, which can take long: a cancel by then sends nothing.
                    checkCancelled()
                    val count = minOf(CHUNK_BYTES, body.size - start)
                    if (start + count == body.size) sent = true
                    output.write(body, start, count)
                }
            }
        }

        private fun checkCancelled() {
            if (cancelled.get()) throw IOException("Cancelled")
        }

        private fun configure(
            open: HttpURLConnection,
            request: HttpRequest,
        ) {
            // A redirect would take the key to another place.
            open.instanceFollowRedirects = false
            open.connectTimeout = connectTimeout.inWholeMilliseconds.toInt()
            open.readTimeout = readTimeout.inWholeMilliseconds.toInt()
            open.useCaches = false
            request.headers.forEach(open::setRequestProperty)
            request.body?.let {
                open.requestMethod = "POST"
                open.doOutput = true
                // Without this the platform may send a request a second time on its own, which is billed.
                open.setFixedLengthStreamingMode(it.size)
            }
        }

        private fun readLimited(input: InputStream): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = input.read(buffer)
            while (count >= 0) {
                checkCancelled()
                if (output.size() + count > maxResponseBytes) throw IOException("The answer is too large")
                output.write(buffer, 0, count)
                count = input.read(buffer)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}
