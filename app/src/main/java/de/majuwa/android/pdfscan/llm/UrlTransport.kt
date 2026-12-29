package de.majuwa.android.pdfscan.llm

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
private const val FIRST_ERROR_STATUS = 400

/** [HttpTransport] on [HttpURLConnection], one thread per call. */
class UrlTransport(
    private val connectTimeout: Duration = 30.seconds,
    private val readTimeout: Duration = 180.seconds,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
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
            is SocketTimeoutException -> TransportTimeoutException()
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

        fun send(request: HttpRequest): HttpResponse {
            val open = URI.create(request.url).toURL().openConnection() as HttpURLConnection
            connection = open
            try {
                configure(open, request)
                if (cancelled.get()) throw IOException("Cancelled")
                request.body?.let { body -> open.outputStream.use { it.write(body) } }
                val status = open.responseCode
                val stream = if (status >= FIRST_ERROR_STATUS) open.errorStream else open.inputStream
                val text = stream?.use(::readLimited).orEmpty()
                return HttpResponse(status, text, open.getHeaderField("Retry-After")?.trim()?.toLongOrNull())
            } finally {
                open.disconnect()
            }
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
                if (cancelled.get()) throw IOException("Cancelled")
                if (output.size() + count > maxResponseBytes) throw IOException("The answer is too large")
                output.write(buffer, 0, count)
                count = input.read(buffer)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}
