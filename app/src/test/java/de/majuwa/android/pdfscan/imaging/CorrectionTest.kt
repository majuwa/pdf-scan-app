package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SIDE = 40
private val MID_TONES = listOf(0.45, 0.55, 0.65)

class CorrectionTest {
    /** A candidate mask of 40 x 40 tiles with paper in the given cells (row to column) of the 4 x 4 grid. */
    private fun cells(vararg paper: Pair<Int, Int>) =
        BooleanArray(SIDE * SIDE) { (it / SIDE / 10 to it % SIDE / 10) in paper }

    private fun model(candidates: BooleanArray) = PaperEstimator.startModel(candidates, SIDE, SIDE)

    private fun block(
        rows: IntRange,
        columns: IntRange,
    ) = rows.flatMap { row -> columns.map { row to it } }.toTypedArray()

    @Test
    fun lessThanTwoPercentPaperGivesNone() {
        assertEquals(CorrectionModel.NONE, model(BooleanArray(SIDE * SIDE) { it < 31 }))
        assertEquals(CorrectionModel.UNIFORM, model(BooleanArray(SIDE * SIDE) { it < 32 }))
    }

    @Test
    fun paperInManyCellsGivesCurved() {
        assertEquals(CorrectionModel.CURVED, model(cells(*block(0..2, 0..2))))
        assertEquals(CorrectionModel.CURVED, model(cells(*block(0..3, 0..3))))
    }

    @Test
    fun paperInHalfThePageGivesPlane() {
        // Eight cells, but only two columns.
        assertEquals(CorrectionModel.PLANE, model(cells(*block(0..3, 2..3))))
        assertEquals(CorrectionModel.PLANE, model(cells(*block(1..2, 1..2))))
    }

    @Test
    fun paperInFewCellsOrOneLineGivesUniform() {
        assertEquals(CorrectionModel.UNIFORM, model(cells(0 to 0, 0 to 1, 1 to 0)))
        assertEquals(CorrectionModel.UNIFORM, model(cells(*block(0..0, 0..3))))
    }

    @Test
    fun cellNeedsTenPercentPaper() {
        val thin = BooleanArray(SIDE * SIDE) { it % SIDE % 10 == 0 && it / SIDE % 10 != 0 }
        assertEquals(CorrectionModel.UNIFORM, model(thin))
    }

    @Test
    fun badFitStepsDown() {
        // Two paper brightnesses in a fine checkerboard, which no polynomial follows.
        val page =
            TestPage(560, 560) { u, v ->
                if (((u * 8).toInt() + (v * 8).toInt()) % 2 == 0) scaled(WARM, 1.05) else scaled(WARM, 0.91)
            }
        assertEquals(CorrectionModel.UNIFORM, page.estimate().model)
    }

    private fun assertNeutralAndEven(
        page: TestPage,
        vararg positions: Pair<Double, Double>,
    ) {
        val result = page.corrected()
        for ((u, v) in positions) {
            val colour = page.sample(result, u, v)
            assertTrue(colour.max() - colour.min() < 0.02)
            colour.forEach { assertEquals(0.97, it, 0.02) }
        }
    }

    @Test
    fun warmLightWithAFalloff() {
        val page = TestPage { u, _ -> scaled(WARM, 1 - 0.3 * u) }
        assertEquals(CorrectionModel.CURVED, page.estimate().model)
        assertNeutralAndEven(page, 0.01 to 0.5, 0.5 to 0.5, 0.99 to 0.5)
    }

    @Test
    fun printedPhotosDoNotChangeThePaperAround() {
        val paint = noise()
        val page =
            TestPage { u, v ->
                when {
                    u in 0.3..0.7 && v in 0.2..0.45 -> paint(u, v)
                    u in 0.2..0.8 && v in 0.6..0.8 -> scaled(WARM, 0.35)
                    isInk(u, v) -> scaled(WARM, 0.2)
                    else -> scaled(WARM, 1 - 0.2 * u)
                }
            }
        // Positions between the text lines, next to and between the photos.
        assertNeutralAndEven(page, 0.25 to 0.32, 0.75 to 0.32, 0.5 to 0.53, 0.5 to 0.87, 0.05 to 0.05)
    }

    @Test
    fun largePhotoOnATextPage() {
        val paint = noise()
        val page =
            TestPage { u, v ->
                when {
                    u < 0.5 -> paint(u, v)
                    isInk(u, v) -> scaled(WARM, 0.2)
                    else -> scaled(WARM, 1 - 0.3 * v)
                }
            }
        assertEquals(CorrectionModel.PLANE, page.estimate().model)
        assertNeutralAndEven(page, 0.75 to 0.02, 0.75 to 0.51, 0.75 to 0.99)
    }

    @Test
    fun paperInOneCornerOnlyGivesTheSameCorrectionEverywhere() {
        val paint = noise()
        val page = TestPage { u, v -> if (u < 0.22 && v < 0.22) WARM else paint(u, v) }
        val field = page.estimate()
        assertEquals(CorrectionModel.UNIFORM, field.model)
        for (channel in 0..2) {
            assertEquals(WARM[channel], field.valueAt(0.0, 0.0, channel), 0.005)
            assertEquals(field.valueAt(0.0, 0.0, channel), field.valueAt(1.0, 1.0, channel), 0.0)
        }
    }

    @Test
    fun pageWithoutPaperStaysUnchanged() {
        val page = TestPage(paint = noise())
        val field = page.estimate()
        assertEquals(CorrectionModel.NONE, field.model)
        assertArrayEquals(page.pixels, page.corrected(field))
    }

    @Test
    fun darkPhotoAtTheEdgeIsNotBrightenedMoreThanTheDarkestPaper() {
        val photo = 0.2
        val page = TestPage { u, _ -> if (u > 0.7) scaled(WARM, photo) else scaled(WARM, 1 - 0.3 * u) }
        val result = page.sample(page.corrected(), 0.99, 0.5)
        val darkestPaper = 1 - 0.3 * 0.7
        result.forEach { assertTrue(it <= photo / darkestPaper * 0.97 / 0.95 + 0.01) }
    }

    /** A flat area without paper must not be brightened beyond what the darkest paper needs. */
    private fun assertNotWashedOut(
        factor: Double,
        darkestPaper: Double,
        page: TestPage,
        position: Pair<Double, Double>,
    ) {
        val result = page.sample(page.corrected(), position.first, position.second)
        val limit = WARM.map { it * factor / (it * darkestPaper) * 0.97 / 0.95 + 0.01 }
        result.forEachIndexed { channel, value ->
            assertTrue("$factor at $position: $value", value <= limit[channel])
        }
    }

    @Test
    fun flatMidToneAreaAtThePageEdgeStaysDark() {
        for (factor in MID_TONES) {
            val page = TestPage { u, _ -> scaled(WARM, if (u > 0.7) factor else 1.0) }
            assertNotWashedOut(factor, 1.0, page, 0.99 to 0.5)
            assertNotWashedOut(factor, 1.0, page, 0.85 to 0.1)
        }
    }

    @Test
    fun flatMidToneAreaNextToPaperWithAFalloffStaysDark() {
        for (factor in MID_TONES) {
            // The area has this share of the brightness of the paper next to it.
            val area = factor * (1 - 0.3 * 0.7)
            val page = TestPage { u, _ -> scaled(WARM, if (u > 0.7) area else 1 - 0.3 * u) }
            assertNotWashedOut(area, 1 - 0.3 * 0.7, page, 0.99 to 0.5)
            val paper = page.sample(page.corrected(), 0.3, 0.5)
            paper.forEach { assertEquals(0.97, it, 0.02) }
        }
    }

    @Test
    fun largeFlatMidToneAreaStaysDark() {
        for (factor in MID_TONES) {
            // More flat area than paper, and an area inside the page.
            val half = TestPage { _, v -> scaled(WARM, if (v > 0.4) factor else 1.0) }
            assertNotWashedOut(factor, 1.0, half, 0.5 to 0.8)
            val inner = TestPage { u, v -> scaled(WARM, if (u in 0.2..0.8 && v in 0.3..0.7) factor else 1.0) }
            assertNotWashedOut(factor, 1.0, inner, 0.5 to 0.5)
        }
    }

    @Test
    fun paperBehindAPhotoAcrossThePageIsStillCorrected() {
        val paint = noise()
        val page = TestPage { u, v -> if (v in 0.35..0.65) paint(u, v) else scaled(WARM, 1 - 0.3 * v) }
        assertNeutralAndEven(page, 0.5 to 0.05, 0.5 to 0.3, 0.5 to 0.7, 0.5 to 0.95)
    }

    @Test
    fun previewAndExportSizeGetTheSameCorrection() {
        val field = TestPage { u, v -> scaled(WARM, 1 - 0.2 * u - 0.1 * v) }.estimate()
        val small = TestPage(100, 140) { _, _ -> scaled(WARM, 0.5) }
        val large = TestPage(300, 420) { _, _ -> scaled(WARM, 0.5) }
        val smallResult = small.corrected(field)
        val largeResult = large.corrected(field)
        for (position in listOf(0.105, 0.505, 0.905)) {
            val expected = small.sample(smallResult, position, position)
            assertArrayEquals(expected, large.sample(largeResult, position, position), 0.005)
        }
    }

    @Test
    fun bandsEqualOneFullPass() {
        val page = TestPage(200, 280) { u, v -> scaled(WARM, 1 - 0.2 * u - 0.1 * v) }
        val field = page.estimate()
        val banded = IntArray(page.pixels.size)
        for (row in 0 until page.height step 33) {
            val rows = minOf(33, page.height - row)
            val band = page.pixels.copyOfRange(row * page.width, (row + rows) * page.width)
            field.apply(band, page.width, page.height, row, rows)
            band.copyInto(banded, row * page.width)
        }
        assertArrayEquals(page.corrected(field), banded)
    }
}
