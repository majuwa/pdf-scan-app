package de.majuwa.android.pdfscan.llm

/** Below this part of the recognised words an answer is about something else. */
private const val MIN_ANCHORED = 0.3

/** What a model says instead of, or about, a transcription. */
private val REMARK =
    Regex(
        "i'?m sorry|i am sorry|\\bi (can ?not|can't|am unable|'m unable|am not able|won't|will not)\\b|" +
            "unable to (read|transcribe)|(cannot|can't) (be )?(read|transcribed?)|" +
            "no (legible |readable |visible |discernible )?(text|words)\\b|nothing (legible|readable)|" +
            "(text|words?) (is|are) (not (legible|readable|visible)|illegible)|there (is|are) no\\b|" +
            "(the|this) (image|crop|picture|photo) (is|shows|contains|does not|appears)|" +
            "kein(en)? (lesbare[nr]? )?text\\b|^\\W*(no text|illegible|blank|empty)\\W*$",
        RegexOption.IGNORE_CASE,
    )

/**
 * Where no word was recognised nothing can contradict the pattern, so a remark also has to speak of
 * the picture or the task: pages say "there is no" too.
 */
private val ABOUT_TASK =
    Regex(
        "text|image|crop|picture|photo|read|transcri|legible|visible|assist|help with|copyright|" +
            "^\\W*(illegible|blank|empty)\\W*$",
        RegexOption.IGNORE_CASE,
    )

/** A line that announces the transcription. */
private val PREAMBLE =
    Regex(
        "^\\W*((sure|certainly|okay)\\W+)?" +
            "(here('s| is| are)\\b.*(transcri|text).*|(the )?transcription( of .*)?):\\W*$",
        RegexOption.IGNORE_CASE,
    )

private fun isRemark(
    line: String,
    recognised: Boolean,
): Boolean = REMARK.containsMatchIn(line) && (recognised || ABOUT_TASK.containsMatchIn(line))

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
 * Whether what is left of the answer without remarks reads this area: confirmed by enough of the
 * recognised words, above all the confident ones.
 */
internal fun readsArea(
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Boolean {
    val found = anchored(tokens, ocr).keys
    val confident = ocr.indices.filter { ocr[it].confident }
    return found.size >= ocr.size * MIN_ANCHORED && confident.count { it in found } * 2 >= confident.size
}

/**
 * The tokens without preambles and without lines of remarks, and what was taken out. A line that
 * the recognition confirms for at least half is text of the page, whatever it says.
 */
internal fun withoutRemarks(
    tokens: List<Token>,
    ocr: List<OcrWord>,
): Pair<List<Token>, List<Token>> {
    val confirmed = anchored(tokens, ocr).values.map { tokens[it].line }
    val remarks =
        tokens
            .groupBy { it.line }
            .filter { (line, words) ->
                val text = normalised(words.joinToString(" ") { it.text.orEmpty() })
                val unconfirmed = confirmed.count { it == line } * 2 < words.size
                unconfirmed && (PREAMBLE.containsMatchIn(text) || isRemark(text, ocr.isNotEmpty()))
            }.keys
    return tokens.partition { it.line !in remarks }
}
