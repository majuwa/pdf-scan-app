package de.majuwa.android.pdfscan.llm

/** A word of an answer. [text] is null for a word that the model could not infer. */
internal data class Token(
    val text: String?,
    val marked: Boolean,
    val line: Int,
)

private const val INFERRED = "[g:"
private const val ILLEGIBLE = "[?]"

/** The words of a transcription with `[g:word]` and `[?]` marks. A mark applies to the whole word. */
internal fun parseTranscription(content: String): List<Token> {
    val tokens = mutableListOf<Token>()
    content
        .lines()
        .filterNot { it.trim().startsWith("```") }
        .forEachIndexed { line, text -> LineParser(withoutMarkdown(text), line, tokens).parse() }
    return tokens
}

private val HEADING = Regex("^\\s*#{1,6}\\s+")
private val STRONG = Regex("\\*\\*|__|`")

/** A single star or underscore around words; one alone is printed text. */
private val EMPHASIS = Regex("(?<![\\p{L}\\p{N}])([*_])(?=\\S)(.+?)(?<=\\S)\\1(?![\\p{L}\\p{N}])")

/** Removes the marks of headings and emphasis, which models add although the page has none. */
private fun withoutMarkdown(line: String): String =
    line.replace(HEADING, "").replace(STRONG, "").replace(EMPHASIS, "$2")

private class LineParser(
    private val text: String,
    private val line: Int,
    private val tokens: MutableList<Token>,
) {
    private val word = StringBuilder()
    private var marked = false
    private var illegible = false
    private var inMark = false

    fun parse() {
        var index = 0
        while (index < text.length) index += step(index)
        end()
    }

    /** Reads what starts at [index] and returns its length. */
    private fun step(index: Int): Int {
        val char = text[index]
        return when {
            text.startsWith(ILLEGIBLE, index) -> {
                illegible = true
                ILLEGIBLE.length
            }

            text.startsWith(INFERRED, index) -> {
                inMark = true
                marked = true
                INFERRED.length
            }

            char == ']' && inMark -> {
                inMark = false
                1
            }

            else -> {
                read(char)
                1
            }
        }
    }

    private fun read(char: Char) {
        if (char.isWhitespace()) {
            end()
        } else {
            word.append(char)
            if (inMark) marked = true
        }
    }

    private fun end() {
        if (illegible) {
            tokens.add(Token(null, true, line))
        } else if (word.isNotEmpty()) {
            tokens.add(Token(word.toString(), marked, line))
        }
        word.clear()
        illegible = false
        marked = inMark
    }
}
