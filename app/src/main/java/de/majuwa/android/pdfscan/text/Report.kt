package de.majuwa.android.pdfscan.text

import de.majuwa.android.pdfscan.llm.Corrected

/** A word recognised with less confidence than this is uncertain. Untuned. */
const val MIN_CONFIDENCE = 0.6f

private const val THIRD = 1.0 / 3

/** Whether a person should check this word. */
fun Word.isUncertain(glare: List<Box>): Boolean = confidence < MIN_CONFIDENCE || glare.any { it.overlaps(box) }

enum class Vertical { TOP, MIDDLE, BOTTOM }

enum class Horizontal { LEFT, CENTRE, RIGHT }

/** Where on the page an area lies, by its centre. */
data class Position(
    val vertical: Vertical,
    val horizontal: Horizontal,
) {
    companion object {
        fun of(box: Box): Position {
            val x = (box.left + box.right) / 2
            val y = (box.top + box.bottom) / 2
            return Position(
                Vertical.entries[third(y)],
                Horizontal.entries[third(x)],
            )
        }

        private fun third(value: Double): Int = (value / THIRD).toInt().coerceIn(0, 2)
    }
}

/** The uncertain words of one line, with the whole line as context. */
data class UncertainLine(
    val line: String,
    val words: List<String>,
)

/** What could be checked on a page. */
enum class Checked {
    /** Glare and text. */
    ALL,

    /** Only glare: the text could not be read. */
    GLARE_ONLY,

    /** The page could not be read at all. */
    NOTHING,
}

/** What a person should check on the page [id], number [number] of the scan. */
data class PageReport(
    val id: String,
    val number: Int,
    val checked: Checked,
    val areas: List<Position> = emptyList(),
    val lines: List<UncertainLine> = emptyList(),
    val glareJudged: Boolean = true,
    /** Areas that were to be read by a model and were not. */
    val notRead: List<Position> = emptyList(),
    /** Where a model could not read a word at all. */
    val illegible: List<Position> = emptyList(),
    /** Words that a model gave and that are not in the text. */
    val unplaced: List<String> = emptyList(),
    /** Whether the page is to be retyped, so that a wrong word is visible. */
    val retyped: Boolean = false,
    /** Areas that are covered with the colour of their surroundings, so not from the photo. */
    val filled: List<Position> = emptyList(),
    /** Whether filling is on and it is not known where the export fills. */
    val fillUnknown: Boolean = false,
) {
    companion object {
        /** [model] is the text after models read the page; it replaces the recognised one. */
        fun of(
            id: String,
            number: Int,
            reading: PageReading?,
            model: Corrected? = null,
        ): PageReport {
            val glare = reading?.currentGlare ?: return PageReport(id, number, Checked.NOTHING)
            val text = reading.currentText
            val lines = model?.uncertain ?: uncertainLines(text, glare.covered)
            val checked = if (text == null && model == null) Checked.GLARE_ONLY else Checked.ALL
            return PageReport(
                id,
                number,
                checked,
                glare.areas.map(Position::of),
                lines,
                glare.judged,
                notRead =
                    model
                        ?.notRead
                        .orEmpty()
                        .map(Position::of)
                        .distinct(),
                illegible =
                    model
                        ?.illegible
                        .orEmpty()
                        .map(Position::of)
                        .distinct(),
                unplaced = model?.unplaced.orEmpty(),
            )
        }

        private fun uncertainLines(
            text: PageText?,
            covered: List<Box>,
        ): List<UncertainLine> =
            text?.lines.orEmpty().mapNotNull { line ->
                val uncertain = line.words.filter { it.isUncertain(covered) }.map { it.text }
                uncertain
                    .takeIf { it.isNotEmpty() }
                    ?.let { UncertainLine(line.words.joinToString(" ") { it.text }, it) }
            }
    }
}

/** The words of a report in the language of the reader. */
interface ReportWords {
    val title: String

    /** Says that words that were not recognised at all cannot be listed. */
    val note: String

    val nothingFound: String

    val textUnread: String

    val glareUnjudged: String

    val pageUnread: String

    /** Ends a report that had to be cut. */
    val shortened: String

    fun page(number: Int): String

    fun area(position: Position): String

    fun line(line: UncertainLine): String

    fun notRead(position: Position): String

    fun illegible(position: Position): String

    fun unplaced(words: List<String>): String

    /** Says that the area was filled and does not come from the photo. */
    fun filled(position: Position): String

    /** Says that filling is on and that the filled areas are not known. */
    val fillUnknown: String

    /** Says that the page may hold retyped text that has to be compared with the original. */
    val retyped: String
}

/** The sentences of one page, in the order in which they are shown. */
fun PageReport.sentences(words: ReportWords): List<String> {
    val typed = listOfNotNull(words.retyped.takeIf { retyped })
    if (checked == Checked.NOTHING) {
        return listOf(words.pageUnread) + typed + listOfNotNull(words.fillUnknown.takeIf { fillUnknown })
    }
    val notes =
        listOfNotNull(
            words.textUnread.takeIf { checked == Checked.GLARE_ONLY },
            words.glareUnjudged.takeUnless { glareJudged },
        )
    val model =
        notRead.map(words::notRead) +
            illegible.map(words::illegible) +
            listOfNotNull(unplaced.takeIf { it.isNotEmpty() }?.let(words::unplaced))
    val unknown = listOfNotNull(words.fillUnknown.takeIf { fillUnknown })
    val found =
        notes + areas.map(words::area) + filled.map(words::filled) + unknown + lines.map(words::line) + model
    return typed + found.ifEmpty { listOf(words.nothingFound) }
}

/** A share sheet cannot take texts without limit. */
private const val MAX_SHARED = 100_000

/** The report as plain text for sharing, at most about [limit] characters. */
fun reportText(
    pages: List<PageReport>,
    words: ReportWords,
    limit: Int = MAX_SHARED,
): String {
    val text = StringBuilder("${words.title}\n${words.note}\n")
    for (page in pages) {
        for (line in listOf("", words.page(page.number)) + page.sentences(words)) {
            if (text.length + line.length > limit) return text.append(words.shortened).append('\n').toString()
            text.append(line).append('\n')
        }
    }
    return text.toString()
}
