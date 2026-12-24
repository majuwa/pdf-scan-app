package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import de.majuwa.android.pdfscan.imaging.PaperThresholds as Limits

/** Finds the paper white of a page from a small rendering of it. */
object PaperEstimator {
    fun estimate(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): PaperField {
        val grid = TileGrid.of(pixels, width, height)
        val candidates = grid.paperCandidates()
        val paper = grid.tiles.filterIndexed { index, _ -> candidates[index] }
        var model = startModel(candidates, grid.columns, grid.rows)
        while (model != CorrectionModel.NONE) {
            val coefficients = List(CHANNELS) { fitChannel(paper, it, model) }.filterNotNull()
            val fits =
                coefficients.size == CHANNELS &&
                    (
                        model == CorrectionModel.UNIFORM ||
                            paper.count { misses(it, coefficients) } <= Limits.MAX_MISS_SHARE * paper.size
                    )
            // Only tiles that follow the fit set the range of the field.
            if (fits) return field(model, coefficients, paper.filterNot { misses(it, coefficients) }.ifEmpty { paper })
            model = CorrectionModel.entries[model.ordinal - 1]
        }
        val unused = DoubleArray(CHANNELS)
        return PaperField(CorrectionModel.NONE, List(CHANNELS) { DoubleArray(TERMS) }, unused, unused)
    }

    /** The model that the amount and spread of paper allow. */
    internal fun startModel(
        candidates: BooleanArray,
        columns: Int,
        rows: Int,
    ): CorrectionModel {
        if (candidates.count { it } < Limits.MIN_PAPER_SHARE * candidates.size) return CorrectionModel.NONE

        val side = Limits.COVERAGE_CELLS
        val tiles = IntArray(side * side)
        val paper = IntArray(side * side)
        for (index in candidates.indices) {
            val cell = (index / columns * side / rows) * side + index % columns * side / columns
            tiles[cell]++
            if (candidates[index]) paper[cell]++
        }
        val covered = (0 until side * side).filter { tiles[it] > 0 && paper[it] >= Limits.MIN_CELL_SHARE * tiles[it] }
        val lines = minOf(covered.map { it / side }.distinct().size, covered.map { it % side }.distinct().size)
        return when {
            covered.size >= Limits.CURVED_MIN_CELLS && lines >= Limits.CURVED_MIN_LINES -> CorrectionModel.CURVED
            covered.size >= Limits.PLANE_MIN_CELLS && lines >= Limits.PLANE_MIN_LINES -> CorrectionModel.PLANE
            else -> CorrectionModel.UNIFORM
        }
    }

    private fun misses(
        tile: Tile,
        coefficients: List<DoubleArray>,
    ): Boolean {
        val terms = basis(tile.u, tile.v)
        return (0 until CHANNELS).any {
            abs(tile.colour[it] - evaluate(coefficients[it], terms)) > Limits.MAX_RESIDUAL
        }
    }

    private fun field(
        model: CorrectionModel,
        coefficients: List<DoubleArray>,
        paper: List<Tile>,
    ): PaperField {
        fun bound(value: Double) = value.coerceAtLeast(Limits.FIELD_FLOOR)

        val lower = DoubleArray(CHANNELS) { c -> bound(Limits.CLAMP_BELOW * paper.minOf { it.colour[c] }) }
        val upper = DoubleArray(CHANNELS) { c -> bound(Limits.CLAMP_ABOVE * paper.maxOf { it.colour[c] }) }
        return PaperField(model, coefficients, lower, upper)
    }
}
