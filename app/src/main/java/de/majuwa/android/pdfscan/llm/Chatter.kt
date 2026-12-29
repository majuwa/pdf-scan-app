package de.majuwa.android.pdfscan.llm

/** Below this part of the recognised words an answer is about something else. */
private const val MIN_ANCHORED = 0.3

/** A real transcription that happens to hold such a phrase confirms more of the recognition. */
private const val SURE_ANCHORED = 0.8

/** What a model says instead of, or about, a transcription. */
private val META =
    Regex(
        "i'?m sorry|i am sorry|\\bi (can ?not|can't|am unable|'m unable|am not able|won't|will not)\\b|" +
            "unable to (read|transcribe)|(cannot|can't) (be )?(read|transcribed?)|" +
            "no (legible |readable |visible |discernible )?(text|words)\\b|nothing (legible|readable)|" +
            "(text|words?) (is|are) (not (legible|readable|visible)|illegible)|there (is|are) no\\b|" +
            "(the|this) (image|crop|picture|photo) (is|shows|contains|does not|appears)|" +
            "here('s| is| are) the\\b|transcription:|kein(en)? (lesbare[nr]? )?text\\b|" +
            "^\\W*(no text|illegible|blank|empty)\\W*$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
    )

private fun isMeta(text: String): Boolean = META.containsMatchIn(normalised(text))

/** The recognised words that [tokens] read too, by their index, with the index of the token. */
internal fun anchored(
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Map<Int, Int> =
    align(tokens.map { it.text }, ocr.map { it.word.text })
        .mapNotNull { pair ->
            val token = pair.first ?: return@mapNotNull null
            val word = pair.second ?: return@mapNotNull null
            (word to token).takeIf { anchors(tokens[token].text, ocr[word].word.text) }
        }.toMap()

/**
 * Whether the answer reads this area: not a refusal or remark, and confirmed by enough of the
 * recognised words, above all the confident ones.
 */
internal fun readsArea(
    content: String,
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Boolean {
    val found = anchored(tokens, ocr).keys
    if (isMeta(content) && (ocr.isEmpty() || found.size < ocr.size * SURE_ANCHORED)) return false
    val confident = ocr.indices.filter { ocr[it].confident }
    return found.size >= ocr.size * MIN_ANCHORED && confident.count { it in found } * 2 >= confident.size
}

/** The tokens without lines of remarks, which hold no recognised word. */
internal fun withoutRemarks(
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Pair<List<Token>, List<Token>> {
    val real = anchored(tokens, ocr).values.map { tokens[it].line }.toSet()
    val remarks =
        tokens
            .groupBy { it.line }
            .filter { (line, words) -> line !in real && isMeta(words.joinToString(" ") { it.text.orEmpty() }) }
            .keys
    return tokens.partition { it.line !in remarks }
}
