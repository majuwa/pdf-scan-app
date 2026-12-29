package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A line of words that fill the width in equal parts. */
internal fun line(
    words: String,
    top: Double,
    block: Int = 0,
    confidence: Float = 0.9f,
): TextLine {
    val parts = words.split(" ")
    val width = 0.8 / parts.size
    return TextLine(
        parts.mapIndexed { i, text ->
            Word(text, Box(0.1 + i * width, top, 0.1 + i * width + width * 0.9, top + 0.02), confidence)
        },
        block,
    )
}

internal fun page(vararg lines: TextLine) = PageText(lines.toList())

internal fun completion(
    content: String,
    finish: String = "stop",
    cost: Double = 0.001,
): String =
    buildJsonObject {
        putJsonArray("choices") {
            add(
                buildJsonObject {
                    put("finish_reason", finish)
                    putJsonObject("message") { put("content", content) }
                },
            )
        }
        putJsonObject("usage") { put("cost", cost) }
    }.toString()

internal fun ok(content: String) = HttpResponse(200, completion(content))

/** Which model and whether zero data retention a request asks for, and its words limit. */
internal class Sent(
    request: HttpRequest,
) {
    private val body = Json.parseToJsonElement(checkNotNull(request.body).decodeToString()).jsonObject
    val json = body
    val model = body.getValue("model").jsonPrimitive.content
    val strict = "zdr" in body.getValue("provider").jsonObject
    val images =
        body
            .getValue("messages")
            .jsonArray[0]
            .jsonObject
            .getValue("content")
            .jsonArray.size - 1
}

/** Answers at once with what [reply] gives. A null reply stays open until cancelled. */
internal class FakeTransport(
    var reply: (HttpRequest) -> Result<HttpResponse>?,
) : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    var cancelled = 0

    override fun start(
        request: HttpRequest,
        done: (Result<HttpResponse>) -> Unit,
    ): HttpCall {
        requests += request
        reply(request)?.let(done)
        return HttpCall { cancelled++ }
    }
}

internal fun answers(vararg responses: HttpResponse): FakeTransport {
    val queue = ArrayDeque(responses.toList())
    return FakeTransport { Result.success(queue.removeFirst()) }
}
