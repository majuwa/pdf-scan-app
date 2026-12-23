package de.majuwa.android.pdfscan.render

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

/**
 * Renders real pages for a visual check; skipped without input. `docs/architecture.md` says how to
 * run it. Each line of `pages.txt` is `file x1 y1 x2 y2 x3 y3 x4 y4 [turns] [format]`: the corners
 * in pixels of the upright photo, clockwise from the top left of the page; the format is `a4`
 * (default), `a5`, `letter` or `WIDTHxHEIGHT` in mm.
 */
@RunWith(AndroidJUnit4::class)
class RealPagesTest {
    @Test
    fun renderPages() {
        val files = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        // Created here, because the app may not be able to read a folder that adb created.
        val input = File(files, "real-pages").apply { mkdirs() }
        assumeTrue("No photos in ${input.path}", !input.list().isNullOrEmpty())
        val results = File(files, "real-pages-results").apply { mkdirs() }
        val lines =
            File(input, "pages.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val report = lines.map { render(input, results, it) }
        File(results, "report.txt").writeText(report.joinToString("\n", postfix = "\n"))
    }

    private fun render(
        input: File,
        results: File,
        line: String,
    ): String {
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
        val format = format(parts.getOrNull(10) ?: "a4")
        val page = Page(parts[0], outline, turns)

        val rendered = runBlocking { PageRenderer().render(file, page, format) }
        File(results, "${file.nameWithoutExtension}.jpg").writeBytes(encodeJpeg(rendered.bitmap))

        val paper = checkNotNull(rendered.paper)
        val centre = (0..2).joinToString(" ") { String.format(Locale.ROOT, "%.3f", paper.valueAt(0.5, 0.5, it)) }
        return "${parts[0]}: ${paper.model}, ${rendered.bitmap.width} x ${rendered.bitmap.height}, " +
            "paper at the centre $centre"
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
