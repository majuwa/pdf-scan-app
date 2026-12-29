package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.Face
import de.majuwa.android.pdfscan.text.PageText
import de.majuwa.android.pdfscan.text.SetLine
import de.majuwa.android.pdfscan.text.SetPage
import de.majuwa.android.pdfscan.text.SetWord
import de.majuwa.android.pdfscan.text.TextLine
import de.majuwa.android.pdfscan.text.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/** A real colour JPEG of 16 x 24 pixels, red above blue. */
private const val JPEG =
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAYEBQYFBAYGBQYHBwYIChAKCgkJChQODwwQFxQYGBcUFhYaHSUfGhsjHBYWICwgIyYn" +
        "KSopGR8tMC0oMCUoKSj/2wBDAQcHBwoIChMKChMoGhYaKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgo" +
        "KCgoKCgoKCj/wAARCAAYABADASIAAhEBAxEB/8QAFgABAQEAAAAAAAAAAAAAAAAAAAEG/8QAFRABAQAAAAAAAAAAAAAAAAAAABH/" +
        "xAAWAQEBAQAAAAAAAAAAAAAAAAAHBAb/xAAcEQABBAMBAAAAAAAAAAAAAAAAAgUWU6Gi0dL/2gAMAwEAAhEDEQA/AM8JSoY8415T" +
        "02cvZ7tVeSAE0ET/2Q=="

/** A white JPEG of 8 x 8 pixels. */
private const val WHITE_JPEG =
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAx" +
        "NDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIy" +
        "MjIyMjIyMjL/wAARCAAIAAgDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUF" +
        "BAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVW" +
        "V1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi" +
        "4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAEC" +
        "AxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVm" +
        "Z2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq" +
        "8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD3+iiigD//2Q=="

private const val TIMEOUT_SECONDS = 30L

/** Checks a written file with programs that other people read PDFs with; skipped where they are not installed. */
class PdfToolsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun document(): File {
        val jpeg = Base64.getDecoder().decode(JPEG)
        val file = folder.newFile("pages.pdf")
        file.outputStream().use { output ->
            val writer = PdfWriter(output)
            writer.addPage(jpeg, 16, 24, 210.0, 297.0)
            writer.addPage(jpeg, 16, 24, 297.0, 210.0)
            writer.addPage(jpeg, 16, 24, 148.0, 210.0)
            writer.finish()
        }
        return file
    }

    /** The output of a tool that must end in time, with exit code 0 and nothing on the error stream. */
    private fun run(vararg command: String): String {
        val installed =
            System
                .getenv("PATH")
                .orEmpty()
                .split(File.pathSeparator)
                .any { File(it, command[0]).canExecute() }
        assumeTrue("${command[0]} is not installed", installed)
        // Into files, so that the tool never waits for a full pipe.
        val output = folder.newFile()
        val errors = folder.newFile()
        val process = ProcessBuilder(*command).redirectOutput(output).redirectError(errors).start()
        val ended = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly()
        assertTrue("${command[0]} did not end", ended)
        val text = output.readText() + errors.readText()
        assertEquals(text, 0, process.exitValue())
        assertEquals("", errors.readText())
        return output.readText()
    }

    @Test
    fun qpdfFindsNoError() {
        val report = run("qpdf", "--check", document().path)

        assertTrue(report, !report.contains("warning", ignoreCase = true))
    }

    /** One A4 page with the words of [lines]. */
    private fun textDocument(vararg lines: TextLine): File {
        val file = folder.newFile("text.pdf")
        file.outputStream().use { output ->
            val writer = PdfWriter(output)
            val jpeg = Base64.getDecoder().decode(JPEG)
            writer.addPage(jpeg, 16, 24, 210.0, 297.0, PageText(lines.toList()))
            writer.finish()
        }
        return file
    }

    private fun line(
        top: Double,
        vararg words: Pair<String, ClosedFloatingPointRange<Double>>,
    ) = TextLine(words.map { (text, x) -> Word(text, Box(x.start, top, x.endInclusive, top + 0.03), 1f) })

    private fun germanText() =
        textDocument(
            line(0.1, "Größe" to 0.1..0.3, "über" to 0.33..0.45, "alles" to 0.48..0.6),
            line(0.2, "Zweite" to 0.1..0.35, "Zeile€" to 0.4..0.9),
        )

    @Test
    fun pdftotextReadsTheWordsInOrder() {
        val text = run("pdftotext", "-enc", "UTF-8", germanText().path, "-")

        assertEquals("Größe über alles Zweite Zeile€", text.trim().split(Regex("\\s+")).joinToString(" "))
    }

    @Test
    fun pdftotextFindsTheWordsAtTheirBoxes() {
        val report = run("pdftotext", "-enc", "UTF-8", "-bbox", germanText().path, "-")

        val found =
            Regex("<word xMin=\"([\\d.]+)\" yMin=\"([\\d.]+)\" xMax=\"([\\d.]+)\" yMax=\"([\\d.]+)\">([^<]*)")
                .findAll(report)
                .associate { match -> match.groupValues[5] to match.groupValues.subList(1, 5).map { it.toDouble() } }
        val width = 210.0 / 25.4 * 72
        val height = 297.0 / 25.4 * 72
        val expected =
            mapOf(
                "Größe" to listOf(0.1, 0.1, 0.3, 0.13),
                "alles" to listOf(0.48, 0.1, 0.6, 0.13),
                "Zeile€" to listOf(0.4, 0.2, 0.9, 0.23),
            )
        expected.forEach { (word, box) ->
            val actual = checkNotNull(found[word]) { report }
            box.zip(actual).forEachIndexed { side, (fraction, points) ->
                val length = if (side % 2 == 0) width else height
                assertEquals("$word, side $side", fraction * length, points, 1.0)
            }
        }
    }

    @Test
    fun pdftotextKeepsWordsOfDifferentHeightsInOneLine() {
        fun word(
            text: String,
            left: Double,
            top: Double,
            bottom: Double,
        ) = Word(text, Box(left, top, left + 0.15, bottom), 1f)
        val line =
            TextLine(
                listOf(
                    word("an", 0.1, 0.112, 0.130),
                    word("Tag", 0.27, 0.100, 0.138),
                    word("je", 0.44, 0.104, 0.138),
                    word("nun", 0.61, 0.112, 0.130),
                ),
            )

        val text = run("pdftotext", "-enc", "UTF-8", textDocument(line).path, "-")

        assertEquals(text, listOf("an Tag je nun"), text.lines().map { it.trim() }.filter { it.isNotEmpty() })
    }

    @Test
    fun qpdfFindsNoErrorInTheTextLayer() {
        val report = run("qpdf", "--check", germanText().path)

        assertTrue(report, !report.contains("warning", ignoreCase = true))
    }

    @Test
    fun pdfinfoReportsThreePagesInTheirSize() {
        val report = run("pdfinfo", "-f", "1", "-l", "3", document().path)

        assertTrue(report, Regex("Pages:\\s+3\\n").containsMatchIn(report))
        val sizes = Regex("Page\\s+\\d+ size:\\s+([\\d.]+ x [\\d.]+) pts").findAll(report).map { it.groupValues[1] }
        assertEquals(report, listOf("595.276 x 841.89", "841.89 x 595.276", "419.528 x 595.276"), sizes.toList())
        val rotations = Regex("Page\\s+\\d+ rot:\\s+(\\d+)").findAll(report).map { it.groupValues[1] }
        assertEquals(report, listOf("0", "0", "0"), rotations.toList())
    }

    /** A retyped page: "Größe" and "über" are visible, "Bild" between them is not. */
    private fun retypedDocument(): File {
        fun word(
            text: String,
            left: Double,
            typed: Boolean,
        ): SetWord {
            val word = Word(text, Box(left, 0.085, left + 0.15, 0.105), 1f)
            val face = Face(0.02, 1.0, 0).takeIf { typed }
            return SetWord(word, left, 0.1, 0.15, face)
        }
        val line = SetLine(listOf(word("Größe", 0.1, true), word("Bild", 0.27, false), word("über", 0.44, true)), 0.02)
        val invisible =
            SetLine(listOf(SetWord(Word("Unten", Box(0.1, 0.5, 0.3, 0.52), 1f), 0.1, 0.52, 0.2, null)), 0.02)
        val file = folder.newFile("retyped.pdf")
        file.outputStream().use { output ->
            val writer = PdfWriter(output)
            val jpeg = Base64.getDecoder().decode(WHITE_JPEG)
            writer.addPage(jpeg, 8, 8, 210.0, 297.0, set = SetPage(listOf(line, invisible)))
            writer.finish()
        }
        return file
    }

    @Test
    fun `a retyped page passes qpdf and gives its words once, in order`() {
        val file = retypedDocument()

        val report = run("qpdf", "--check", file.path)
        val text = run("pdftotext", "-enc", "UTF-8", file.path, "-")

        assertTrue(report, !report.contains("warning", ignoreCase = true))
        assertEquals("Größe Bild über Unten", text.trim().split(Regex("\\s+")).joinToString(" "))
    }

    @Test
    fun `the font of retyped words is embedded as a subset with a unicode map`() {
        val report = run("pdffonts", retypedDocument().path)

        val visible = report.lines().single { it.contains("NotoSans") }
        assertTrue(
            report,
            Regex("^[A-Z]{6}\\+NotoSans-Regular\\s+CID TrueType\\s+Identity-H\\s+yes yes yes").containsMatchIn(visible),
        )
    }

    @Test
    fun `a retyped word starts where it is set, and only visible words draw ink`() {
        val file = retypedDocument()
        val bbox = run("pdftotext", "-enc", "UTF-8", "-bbox", file.path, "-")
        val start = Regex("<word xMin=\"([\\d.]+)\"[^>]*>über<").find(bbox)
        assertEquals(bbox, 0.44 * 210.0 / 25.4 * 72, checkNotNull(start).groupValues[1].toDouble(), 1.0)

        val image = File(folder.root, "page")
        run("pdftoppm", "-r", "72", "-gray", "-singlefile", file.path, image.path)
        val pgm = File(image.path + ".pgm").readBytes()
        val width = 596
        val height = 842
        val pixels = pgm.copyOfRange(pgm.size - width * height, pgm.size)

        fun dark(
            left: Double,
            right: Double,
            top: Double,
            bottom: Double,
        ) = ((top * height).toInt() until (bottom * height).toInt()).any { y ->
            ((left * width).toInt() until (right * width).toInt()).any { x ->
                pixels[y * width + x].toInt() and 0xFF <
                    128
            }
        }
        assertTrue(dark(0.1, 0.25, 0.08, 0.11))
        assertTrue(dark(0.44, 0.59, 0.08, 0.11))
        assertTrue(!dark(0.27, 0.42, 0.08, 0.11))
        assertTrue(!dark(0.05, 0.5, 0.49, 0.54))
    }
}
