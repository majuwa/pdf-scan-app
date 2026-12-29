package de.majuwa.android.pdfscan.pdf

import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageText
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
}
