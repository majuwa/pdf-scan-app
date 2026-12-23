package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FitTest {
    private fun falloff(
        u: Double,
        v: Double,
        channel: Int,
        curved: Boolean,
    ): Double {
        val plane = 1 - 0.25 * u - 0.1 * v
        val bend = if (curved) -0.15 * (u - 0.5) * (u - 0.5) + 0.05 * u * v - 0.1 * v * v else 0.0
        return WARM[channel] * (plane + bend)
    }

    private fun assertRecovers(
        model: CorrectionModel,
        outlierShare: Double,
    ) {
        val random = Random(7)
        val tiles =
            List(1600) {
                val u = (it % 40 + 0.5) / 40
                val v = (it / 40 + 0.5) / 40
                val outlier = random.nextDouble() < outlierShare
                val colour =
                    DoubleArray(3) { c ->
                        falloff(u, v, c, model == CorrectionModel.CURVED) * if (outlier) 0.7 else 1.0
                    }
                Tile(u, v, colour, 0.0)
            }
        for (channel in 0..2) {
            val coefficients = fitChannel(tiles, channel, model)!!
            for (tile in tiles) {
                val expected = falloff(tile.u, tile.v, channel, model == CorrectionModel.CURVED)
                assertEquals(expected, evaluate(coefficients, basis(tile.u, tile.v)), 0.02)
            }
        }
    }

    @Test
    fun recoversAWarmFalloff() {
        assertRecovers(CorrectionModel.CURVED, 0.0)
        assertRecovers(CorrectionModel.PLANE, 0.0)
    }

    @Test
    fun ignoresTwentyPercentOutliers() {
        assertRecovers(CorrectionModel.CURVED, 0.2)
        assertRecovers(CorrectionModel.PLANE, 0.2)
    }

    @Test
    fun uniformIsTheMedian() {
        val tiles = listOf(0.5, 0.6, 0.9).map { Tile(0.5, 0.5, DoubleArray(3) { _ -> it }, 0.0) }
        assertEquals(0.6, fitChannel(tiles, 1, CorrectionModel.UNIFORM)!![0], 1e-9)
    }

    @Test
    fun tilesOnOneLineDoNotDetermineAPlane() {
        val tiles = List(20) { Tile(it / 20.0, 0.5, DoubleArray(3) { 0.5 }, 0.0) }
        assertEquals(null, fitChannel(tiles, 0, CorrectionModel.PLANE))
    }

    @Test
    fun strongWarmPaperBecomesNeutral() {
        val page = TestPage { _, _ -> doubleArrayOf(0.62, 0.52, 0.38) }
        val colour = page.sample(page.corrected(), 0.5, 0.5)
        colour.forEach { assertEquals(0.97, it, 0.01) }
    }

    @Test
    fun fieldStaysInTheMeasuredRangeWhereThereIsNoPaper() {
        // Paper with a steep falloff on the left half only; the fit would extrapolate far down.
        val paint = noise()
        val page = TestPage { u, v -> if (u < 0.5) scaled(WARM, 1 - 0.6 * u) else paint(u, v) }
        val field = page.estimate()
        for (channel in 0..2) {
            val darkest = WARM[channel] * (1 - 0.6 * 0.5)
            val brightest = WARM[channel]
            for (i in 0..10) {
                for (j in 0..10) {
                    val value = field.valueAt(i / 10.0, j / 10.0, channel)
                    assertTrue(value >= 0.95 * darkest - 0.005)
                    assertTrue(value <= 1.05 * brightest + 0.005)
                }
            }
        }
    }
}
