package de.majuwa.android.pdfscan.llm

import de.majuwa.android.pdfscan.text.PageText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

/** Word for word the prompt that worked, see `docs/scan-restoration-brief.md` section 4. */
internal val PROMPT =
    """
    Transcribe the crop completely. Keep the printed line breaks and
    end-of-line hyphens exactly. Text may be faint, inverted (light on
    light) or partly missing. Mark words so:
    - clearly legible: plain
    - some letters unreadable, word inferred: [g:word]
    - not inferable: [?]
    Do not silently guess: anything inferred must carry [g:...].
    """.trimIndent()

private const val TOKENS_PER_WORD = 6
private const val BASE_TOKENS = 500

/** Sonnet and Opus always reason, and the reasoning counts against the limit. */
private const val REASONING_TOKENS = 3000
private const val MAX_TOKENS = 12_000

/** Words expected in an area where the recognition read none. */
internal const val UNKNOWN_WORDS = 150

/** An A4 page full of text holds about this many words. */
private const val WORDS_PER_PAGE = 1000
private const val MIN_WORDS = 40

/** The words to expect: recognised ones, or more where the area is large for them. */
internal fun expectedWords(
    base: PageText,
    region: Region,
): Int {
    val recognised = region.lines.sumOf { base.lines[it].words.size }
    val byArea = (region.keep.sumOf { it.area } * WORDS_PER_PAGE).toInt()
    return maxOf(recognised, byArea, MIN_WORDS)
}

/** [retry] is set after an answer that reached its limit. */
internal fun maxTokens(
    step: Step,
    words: Int,
    retry: Boolean = false,
): Int {
    val expected = if (words == 0) UNKNOWN_WORDS else words
    val reasoning = if (step.reasons) REASONING_TOKENS else 0
    val limit = (BASE_TOKENS + reasoning + expected * TOKENS_PER_WORD).coerceAtMost(MAX_TOKENS)
    return if (retry) limit * 2 else limit
}

private val Step.reasons: Boolean get() = this == Step.SONNET || this == Step.OPUS

/** The body of a chat completion with the prompt and the two pictures of one area. */
internal fun requestBody(
    model: String,
    step: Step,
    words: Int,
    images: List<ByteArray>,
    strict: Boolean,
    retry: Boolean = false,
): ByteArray {
    val body: JsonObject =
        buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens(step, words, retry))
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", PROMPT)
                        }
                        images.forEach { image ->
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(image))
                                    put("detail", "high")
                                }
                            }
                        }
                    }
                }
            }
            putJsonObject("provider") {
                put("data_collection", "deny")
                if (strict) put("zdr", true)
            }
            putJsonObject("reasoning") {
                if (step.reasons) put("effort", "low") else put("enabled", false)
            }
            putJsonObject("usage") { put("include", true) }
        }
    return body.toString().toByteArray()
}
