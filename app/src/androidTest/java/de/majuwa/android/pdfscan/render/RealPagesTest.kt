package de.majuwa.android.pdfscan.render

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import kotlin.time.measureTimedValue

/**
 * Renders real pages for a visual check; skipped without input. `docs/architecture.md` says how to
 * run it. Each line of `pages.txt` is `file x1 y1 x2 y2 x3 y3 x4 y4 [turns] [format]`: the corners
 * in pixels of the upright photo, clockwise from the top left of the page; the format is `a4`
 * (default), `a5`, `letter` or `WIDTHxHEIGHT` in mm. Each line gives one image, named after its
 * position and file, and `all.pdf` holds them all, written by the exporter of the app.
 */
@RunWith(AndroidJUnit4::class)
class RealPagesTest {
    /** A line of `pages.txt`. */
    private class Entry(
        val file: File,
        val page: Page,
        val format: PageFormat,
    )

    @Test
    fun renderPages() {
        val files = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        // Created here, because the app may not be able to read a folder that adb created.
        val input = File(files, "real-pages").apply { mkdirs() }
        assumeTrue("No photos in ${input.path}", !input.list().isNullOrEmpty())
        val results = File(files, "real-pages-results").apply { mkdirs() }
        // Read before anything is deleted, so that a mistake in `pages.txt` loses no results.
        val entries =
            File(input, "pages.txt")
                .readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { entry(input, it) }
        // Results of an earlier run must not pass as results of this one.
        results.listFiles().orEmpty().forEach { check(it.delete()) { "Cannot delete ${it.path}" } }

        val renderer = PageRenderer()
        val report = mutableListOf<String>()
        var next = 0
        // The exporter asks for the pages in order. Each line has its own format, not the one of the draft.
        val exporter =
            PdfExporter(results, { _, _, _ ->
                val entry = entries[next++]
                render(renderer, entry, results, "%02d-%s".format(Locale.ROOT, next, entry.file.nameWithoutExtension))
                    .also { report += it.second }
                    .first
            })
        val target = FileTarget(File(results, "all.pdf"))
        try {
            runBlocking { exporter.export(Draft(pages = entries.map { it.page }), target) { _, _ -> } }
        } finally {
            // Also when a page fails, for the pages before it.
            File(results, "report.txt").writeText(report.joinToString("\n", postfix = "\n"))
        }
    }

    /** Writes the image of [entry] as [name] and returns it for the PDF with its line of the report. */
    private suspend fun render(
        renderer: PageRenderer,
        entry: Entry,
        results: File,
        name: String,
    ): Pair<EncodedPage, String> {
        val (rendered, renderTime) = measureTimedValue { renderer.render(entry.file, entry.page, entry.format) }
        val encoded = rendered.encode()
        File(results, "$name.jpg").writeBytes(encoded.jpeg)

        val paper = checkNotNull(rendered.paper)
        val centre = (0..2).joinToString(" ") { String.format(Locale.ROOT, "%.3f", paper.valueAt(0.5, 0.5, it)) }
        return encoded to
            "$name: ${paper.model}, ${encoded.widthPx} x ${encoded.heightPx}, paper at the centre $centre, " +
            "rendered in ${renderTime.inWholeMilliseconds} ms"
    }

    private fun entry(
        input: File,
        line: String,
    ): Entry {
        val parts = line.split(Regex("\\s+"))
        require(parts.size >= 9) { "Expected a file and eight numbers: $line" }
        val file = File(input, parts[0])
        val photo = PhotoDecoder.read(file)
        val (a, b, c, d) =
            parts.subList(1, 9).map { it.toDouble() }.chunked(2).map { (x, y) ->
                Point(x / photo.uprightWidth, y / photo.uprightHeight)
            }
        val outline = Quad(a, b, c, d)
        require(outline.isValid()) { "Invalid outline: $line" }
        val turns = parts.getOrNull(9)?.toInt() ?: 0
        return Entry(file, Page(parts[0], outline, turns), format(parts.getOrNull(10) ?: "a4"))
    }

    private fun format(name: String): PageFormat =
        when (name) {
            "a4" -> {
                PageFormat.A4
            }

            "a5" -> {
                PageFormat.A5
            }

            "letter" -> {
                PageFormat.Letter
            }

            else -> {
                val (width, height) = name.split("x").map { it.toDouble() }
                PageFormat.Custom(width, height)
            }
        }
}
