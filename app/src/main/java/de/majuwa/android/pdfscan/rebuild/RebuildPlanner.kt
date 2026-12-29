package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.PixelSource
import de.majuwa.android.pdfscan.pdf.TrueTypeFont
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.Face
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetLine
import de.majuwa.android.pdfscan.text.SetPage
import de.majuwa.android.pdfscan.text.SetWord
import de.majuwa.android.pdfscan.text.Word
import kotlin.math.ceil
import kotlin.math.floor
import de.majuwa.android.pdfscan.rebuild.RebuildThresholds as Limits

private const val POINTS_PER_INCH = 72.0
private const val MM_PER_INCH = 25.4

/** What is known about a rendered page besides its pixels. */
class RebuildInput(
    /** The text of the page, as it goes into the PDF. */
    val text: PageText,
    /** The height of the page in millimetres. */
    val heightMm: Double,
    /** The resolution of the picture. */
    val dpi: Double,
    /** The parts of the page under glare. */
    val glare: List<Box> = emptyList(),
    /** Boxes of words that the user put back. */
    val keep: List<Box> = emptyList(),
    /** Whether the word is one that the recognition read and no model doubts, by line and place. */
    val certain: (line: Int, word: Int) -> Boolean = { _, _ -> true },
)

/**
 * Decides which words of a page are set as text and what stays of its picture. Nothing is painted
 * white that was not retyped with certainty or is not blank paper.
 */
class RebuildPlanner(
    private val source: PixelSource,
    private val input: RebuildInput,
    private val font: TrueTypeFont,
    /** Called now and then; throws to stop. */
    private val check: () -> Unit = {},
) {
    private val grid = Grid(source.width, source.height, input.dpi)
    private val boxes = input.text.lines.map { line -> line.words.map { pixels(it.box) } }
    private val points = input.heightMm / MM_PER_INCH * POINTS_PER_INCH / source.height

    fun plan(): RebuildResult {
        val lines = input.text.lines
        val candidates =
            lines.indices.map { line ->
                check()
                lines[line].words.indices.mapNotNull { candidate(line, it) }
            }
        val sizes = lineSizes(candidates, lines.map { it.block })
        val fits =
            lines.indices.map { line ->
                sizes[line]
                    ?.takeIf { it * points in Limits.MIN_POINTS..Limits.MAX_POINTS && inOrder(lines[line].words) }
                    ?.let { setLine(candidates[line], it) }
            }

        val accepted = fits.flatMap { it?.fits.orEmpty() }
        val covered =
            input.glare
                .map(::pixels)
                .flatMap(grid::tiles)
                .toSet()
        val kept = keptTiles(source, grid, accepted.map { it.candidate.ink.painted }, covered, check)
        val given = accepted.filter { fit -> kept.pictures.any { it.overlapArea(fit.candidate.ink.painted) > 0 } }
        given.forEach { fit -> grid.tiles(fit.candidate.ink.painted).forEach { kept.tiles[it] = true } }
        val retyped = accepted - given.toSet()

        if (kept.pictureShare > Limits.MAX_PICTURE_SHARE) return RebuildResult.PageImage(Fallback.PICTURES)
        if (retyped.isEmpty()) return RebuildResult.PageImage(Fallback.NO_WORDS)
        return RebuildResult.Retyped(
            SetPage(lines.indices.map { setWords(lines[it].words, fits[it], retyped) }),
            grid,
            kept.tiles,
            retyped.map { it.candidate.ink.painted },
            retyped.size,
            lines.sumOf { it.words.size } - retyped.size,
        )
    }

    private fun pixels(box: Box): Rect =
        Rect(
            floor(box.left * source.width).toInt().coerceIn(0, source.width - 1),
            floor(box.top * source.height).toInt().coerceIn(0, source.height - 1),
            ceil(box.right * source.width).toInt().coerceIn(1, source.width),
            ceil(box.bottom * source.height).toInt().coerceIn(1, source.height),
        )

    /** The word, when everything that can be told without its line speaks for retyping it. */
    private fun candidate(
        line: Int,
        index: Int,
    ): Candidate? {
        val word = input.text.lines[line].words[index]
        if (!allowed(word) || !input.certain(line, index)) return null
        val metrics = font.measure(word.text) ?: return null
        val ink = cleanWord(source, boxes[line][index], room(line, index)) ?: return null
        val fine =
            !underGlare(ink.painted) && !coversNeighbour(ink.painted, line, index) &&
                explains(font.normalise(word.text), ink)
        return if (fine) Candidate(word, ink, metrics) else null
    }

    private fun allowed(word: Word): Boolean {
        val box = word.box
        return word.confidence >= Limits.MIN_CONFIDENCE &&
            // A lone sign says too little about its shape: a bullet, a bar, a dash stay pictures.
            word.text.any(Char::isLetterOrDigit) &&
            box.right > box.left && box.bottom > box.top &&
            input.keep.none {
                (it.left + it.right) / 2 in box.left..box.right && (it.top + it.bottom) / 2 in box.top..box.bottom
            }
    }

    /** Up and down a part of the height; sideways half the gap to the next word of the line. */
    private fun room(
        line: Int,
        index: Int,
    ): Room {
        val own = boxes[line][index]
        val free = ceil(own.height * Limits.MAX_GROWTH).toInt()
        val before = boxes[line].getOrNull(index - 1)
        val after = boxes[line].getOrNull(index + 1)
        return Room(
            left = before?.let { maxOf(0, (own.left - it.right) / 2) } ?: free,
            right = after?.let { maxOf(0, (it.left - own.right) / 2) } ?: free,
            vertical = free,
        )
    }

    private fun underGlare(rect: Rect): Boolean = input.glare.any { pixels(it).overlapArea(rect) > 0 }

    private fun coversNeighbour(
        rect: Rect,
        line: Int,
        index: Int,
    ): Boolean =
        boxes.indices.any { other ->
            boxes[other].indices.any {
                (other != line || it != index) &&
                    boxes[other][it].overlapArea(rect) > boxes[other][it].area * Limits.MAX_NEIGHBOUR_OVERLAP
            }
        }

    /** Whether the words of a line go from left to right, as they do on an upright page. */
    private fun inOrder(words: List<Word>): Boolean =
        words.zipWithNext().all { (first, second) ->
            first.box.left + first.box.right < second.box.left + second.box.right
        }

    private fun setWords(
        words: List<Word>,
        fit: LineFit?,
        retyped: List<Fit>,
    ): SetLine {
        val width = source.width.toDouble()
        val height = source.height.toDouble()
        val set =
            words.map { word ->
                val own = fit?.fits?.firstOrNull { it.candidate.word === word && it in retyped }
                val centre = (word.box.left + word.box.right) / 2
                val baseline = fit?.baseline?.at(centre * width)?.div(height) ?: word.box.bottom
                if (fit == null || own == null) {
                    SetWord(word, word.box.left, baseline, word.box.right - word.box.left, null)
                } else {
                    val face = Face(fit.size / height, own.stretch, own.candidate.ink.colour)
                    SetWord(
                        word,
                        own.penLeft / width,
                        fit.baseline.at(own.candidate.centre) / height,
                        own.advance / width,
                        face,
                    )
                }
            }
        val box = words.map { it.box.bottom - it.box.top }
        val size = fit?.size?.div(height) ?: if (box.isEmpty()) 0.0 else median(box)
        return SetLine(set, size)
    }
}
