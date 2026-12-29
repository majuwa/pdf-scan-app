package de.majuwa.android.pdfscan.llm

import java.io.IOException

/**
 * A request to the service. Deliberately not a data class: its headers hold the key, which must
 * not get into a log through [toString].
 */
class HttpRequest(
    val url: String,
    val headers: Map<String, String>,
    /** Sent with POST; without a body the request is a GET. */
    val body: ByteArray? = null,
)

class HttpResponse(
    val status: Int,
    val body: String,
    val retryAfterSeconds: Long? = null,
)

/** The request was sent and brought no usable answer. It may have been billed. */
class RequestSentException : IOException("The request was sent and brought no answer")

/** A request on its way. */
fun interface HttpCall {
    /** Stops waiting for the answer. Safe on any thread. */
    fun cancel()
}

/** Sends requests. An exception that it reports never holds a part of the request. */
fun interface HttpTransport {
    /** Sends [request] and calls [done] once with the answer or the failure, on any thread. */
    fun start(
        request: HttpRequest,
        done: (Result<HttpResponse>) -> Unit,
    ): HttpCall
}
