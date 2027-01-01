package de.majuwa.android.pdfscan.rebuild

import de.majuwa.android.pdfscan.imaging.IntArrayPixelSource
import de.majuwa.android.pdfscan.pdf.TrueTypeFont
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import kotlin.math.roundToInt

internal const val PAGE_WIDTH = 800
internal const val PAGE_HEIGHT = 1100
internal const val DPI = 150.0
internal const val HEIGHT_MM = PAGE_HEIGHT / DPI * 25.4

internal fun grey(value: Int): Int = (0xFF shl 24) or (value * 0x010101)

internal val PAPER = grey(247)
internal val BLACK = grey(20)

/** Stands for anything on the page that no word holds. */
internal const val FOREIGN = -1

private val font = TrueTypeFont.visible
private const val UPPER_DOTS = "ÄÖÜ"
private const val LOWER_DOTS = "äöüij"

/**
 * A page on which each glyph is a block of its bounds in the font, with the dots of i, j and umlauts
 * as blocks of their own. It knows which word every drawn pixel belongs to.
 */
internal class DrawnPage {
    val pixels = IntArray(PAGE_WIDTH * PAGE_HEIGHT) { PAPER }
    val owner = IntArray(PAGE_WIDTH * PAGE_HEIGHT)
    private val lines = mutableListOf<TextLine>()
    private var words = 0

    /** The word numbers, counted from 1, by line and place. */
    private val numbers = mutableListOf<List<Int>>()

    val text: PageText get() = PageText(lines)

    fun number(
        line: Int,
        word: Int,
    ): Int = numbers[line][word]

    fun fill(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        colour: Int = BLACK,
        by: Int = FOREIGN,
    ) {
        for (y in maxOf(0, top) until minOf(PAGE_HEIGHT, top + height)) {
            for (x in maxOf(0, left) until minOf(PAGE_WIDTH, left + width)) {
                pixels[y * PAGE_WIDTH + x] = colour
                owner[y * PAGE_WIDTH + x] = by
            }
        }
    }

    /**
     * Draws [printed] from [x] on the baseline [baseline] at [size] pixels, and adds its words to the
     * text as [read], which is [printed] unless the recognition is to be wrong. Returns their pen ends.
     */
    fun line(
        printed: String,
        baseline: Int,
        x: Int = 60,
        size: Double = 40.0,
        read: String = printed,
        colour: Int = BLACK,
        confidence: Float = 0.95f,
        slope: Double = 0.0,
        block: Int = 0,
    ) {
        var pen = x.toDouble()
        val scale = size / font.unitsPerEm
        val readWords = read.split(" ")
        val placed = mutableListOf<Word>()
        val placedNumbers = mutableListOf<Int>()
        printed.split(" ").forEachIndexed { index, word ->
            words++
            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = 0
            var bottom = 0
            val base = baseline + (pen - x) * slope

            fun block(
                xMin: Double,
                yMin: Double,
                xMax: Double,
                yMax: Double,
            ) {
                val l = (pen + xMin * scale).roundToInt()
                val r = (pen + xMax * scale).roundToInt()
                val t = (base - yMax * scale).roundToInt()
                val b = (base - yMin * scale).roundToInt()
                fill(l, t, maxOf(1, r - l), maxOf(1, b - t), colour, words)
                left = minOf(left, l)
                top = minOf(top, t)
                right = maxOf(right, l + maxOf(1, r - l))
                bottom = maxOf(bottom, t + maxOf(1, b - t))
            }
            word.forEach { char ->
                val bounds = font.bounds(font.glyph(char))
                val dotted = char in LOWER_DOTS || char in UPPER_DOTS
                if (!dotted) {
                    block(
                        bounds.xMin.toDouble(),
                        bounds.yMin.toDouble(),
                        bounds.xMax.toDouble(),
                        bounds.yMax.toDouble(),
                    )
                } else {
                    // The letter below a clear gap, and one or two dots of 100 units above it.
                    val letter = if (char in UPPER_DOTS) 714.0 else 536.0
                    block(bounds.xMin.toDouble(), bounds.yMin.toDouble(), bounds.xMax.toDouble(), letter)
                    val wide = (bounds.xMax - bounds.xMin).toDouble()
                    val dots = if (char == 'i' || char == 'j') listOf(0.0 to 1.0) else listOf(0.0 to 0.35, 0.65 to 1.0)
                    dots.forEach { (from, to) ->
                        block(
                            bounds.xMin + from * wide,
                            bounds.yMax - 100.0,
                            bounds.xMin + to * wide,
                            bounds.yMax * 1.0,
                        )
                    }
                }
                pen += font.advance(font.glyph(char)) * scale
            }
            pen += font.advance(font.glyph(' ')) * scale
            val box =
                Box(
                    left.toDouble() / PAGE_WIDTH,
                    top.toDouble() / PAGE_HEIGHT,
                    right.toDouble() / PAGE_WIDTH,
                    bottom.toDouble() / PAGE_HEIGHT,
                )
            placed += Word(readWords[index], box, confidence)
            placedNumbers += words
        }
        lines += TextLine(placed, block)
        numbers += listOf(placedNumbers)
    }

    /** Takes a line out of the text, as when the recognition misses it. */
    fun forgetLine(index: Int) {
        lines.removeAt(index)
        numbers.removeAt(index)
    }

    /** Makes the last [count] lines one, as when the recognition joins them. */
    fun join(count: Int) {
        val joined = TextLine(lines.takeLast(count).flatMap { it.words }, lines[lines.size - count].block)
        val all = numbers.takeLast(count).flatten()
        repeat(count) {
            lines.removeAt(lines.lastIndex)
            numbers.removeAt(numbers.lastIndex)
        }
        lines += joined
        numbers += listOf(all)
    }

    /** The pen position before the character [index] of a word drawn from [x] at [size]. */
    fun pen(
        word: String,
        index: Int,
        x: Int = 60,
        size: Double = 40.0,
    ): Double = x + word.take(index).sumOf { font.advance(font.glyph(it)) } * size / font.unitsPerEm

    /** Draws a bridge between the characters [first] and the next one, so that the two touch. */
    fun touch(
        word: String,
        first: Int,
        baseline: Int,
        by: Int,
    ) {
        val scale = 40.0 / font.unitsPerEm
        val left = pen(word, first) + font.bounds(font.glyph(word[first])).xMax * scale
        val right = pen(word, first + 1) + font.bounds(font.glyph(word[first + 1])).xMin * scale
        fill(left.toInt() - 1, baseline - 8, right.toInt() - left.toInt() + 3, 1, BLACK, by)
    }

    /** Draws a sign that the recognition did not read, and lets the box of the word hold it. */
    fun lost(
        line: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
    ) {
        fill(left, top, width, height, BLACK, number(line, 0))
        change(line, 0) {
            val box = it.box
            it.copy(
                box =
                    Box(
                        box.left,
                        minOf(box.top, top.toDouble() / PAGE_HEIGHT),
                        maxOf(box.right, (left + width).toDouble() / PAGE_WIDTH),
                        maxOf(box.bottom, (top + height).toDouble() / PAGE_HEIGHT),
                    ),
            )
        }
    }

    fun change(
        line: Int,
        word: Int,
        change: (Word) -> Word,
    ) {
        lines[line] = lines[line].copy(words = lines[line].words.mapIndexed { i, w -> if (i == word) change(w) else w })
    }

    fun plan(
        glare: List<Box> = emptyList(),
        keep: List<Box> = emptyList(),
        certain: (Int, Int) -> Boolean = { _, _ -> true },
        said: PageText = text,
    ): RebuildResult {
        val input = RebuildInput(said, HEIGHT_MM, DPI, glare, keep, certain, recognised = text)
        return RebuildPlanner(IntArrayPixelSource(pixels, PAGE_WIDTH, PAGE_HEIGHT), input, font).plan()
    }

    /** The page after painting, in bands as the app paints it. */
    fun painted(result: RebuildResult.Retyped): IntArray {
        val copy = pixels.copyOf()
        for (row in 0 until PAGE_HEIGHT step 128) {
            val rows = minOf(128, PAGE_HEIGHT - row)
            val band = copy.copyOfRange(row * PAGE_WIDTH, (row + rows) * PAGE_WIDTH)
            result.paint(band, row, rows)
            band.copyInto(copy, row * PAGE_WIDTH)
        }
        return copy
    }
}

/** The words that are set as text, in reading order. */
internal fun RebuildResult.typed(): List<String> =
    (this as? RebuildResult.Retyped)
        ?.set
        ?.lines
        .orEmpty()
        .flatMap { it.words }
        .filter { it.face != null }
        .map { it.word.text }
