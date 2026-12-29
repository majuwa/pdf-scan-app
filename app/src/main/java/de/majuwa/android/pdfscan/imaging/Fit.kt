package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import de.majuwa.android.pdfscan.imaging.PaperThresholds as Limits

/** Terms of a 2nd-degree polynomial: 1, u, v, u², uv, v². */
internal const val TERMS = 6
internal const val PLANE_TERMS = 3
private const val SINGULAR = 1e-10

internal fun basis(
    u: Double,
    v: Double,
): DoubleArray = doubleArrayOf(1.0, u, v, u * u, u * v, v * v)

internal fun DoubleArray.median(): Double {
    val sorted = sortedArray()
    return (sorted[(size - 1) / 2] + sorted[size / 2]) / 2
}

/**
 * Coefficients of one channel over the paper [tiles] for [model], or null when the tiles
 * do not determine them.
 */
internal fun fitChannel(
    tiles: List<Tile>,
    channel: Int,
    model: CorrectionModel,
): DoubleArray? {
    val terms =
        when (model) {
            CorrectionModel.CURVED -> TERMS
            CorrectionModel.PLANE -> PLANE_TERMS
            CorrectionModel.UNIFORM, CorrectionModel.NONE -> 1
        }
    if (terms == 1) {
        val median = tiles.map { it.colour[channel] }.toDoubleArray().median()
        return DoubleArray(TERMS).also { it[0] = median }
    }
    return reweightedFit(tiles, DoubleArray(tiles.size) { tiles[it].colour[channel] }, terms)
}

/**
 * Coefficients for [values] at the places of [tiles], with less weight for what lies off the fit.
 * With [start], the first weights come from the distance to that value.
 */
internal fun reweightedFit(
    tiles: List<Tile>,
    values: DoubleArray,
    terms: Int,
    start: Double? = null,
): DoubleArray? {
    val rows = tiles.map { basis(it.u, it.v) }
    val weights = DoubleArray(tiles.size) { if (start == null) 1.0 else weightOf(values[it] - start) }
    var coefficients: DoubleArray? = null
    repeat(Limits.FIT_ROUNDS) {
        val solved = leastSquares(rows, values, weights, terms) ?: return null
        coefficients = solved
        for (i in rows.indices) weights[i] = weightOf(values[i] - evaluate(solved, rows[i]))
    }
    return coefficients
}

private fun weightOf(residual: Double): Double {
    val scaled = residual / Limits.FIT_SCALE
    return 1 / (1 + scaled * scaled)
}

internal fun evaluate(
    coefficients: DoubleArray,
    terms: DoubleArray,
): Double {
    var sum = 0.0
    for (i in coefficients.indices) sum += coefficients[i] * terms[i]
    return sum
}

/** Solves the weighted normal equations; the unused higher coefficients stay zero. */
private fun leastSquares(
    rows: List<DoubleArray>,
    values: DoubleArray,
    weights: DoubleArray,
    terms: Int,
): DoubleArray? {
    // The last column holds the right-hand side.
    val matrix = Array(terms) { DoubleArray(terms + 1) }
    for (n in rows.indices) {
        val row = rows[n]
        val weight = weights[n] * weights[n]
        for (i in 0 until terms) {
            for (j in 0 until terms) matrix[i][j] += weight * row[i] * row[j]
            matrix[i][terms] += weight * row[i] * values[n]
        }
    }
    return solve(matrix)?.copyOf(TERMS)
}

/** Gaussian elimination with partial pivoting of an augmented matrix, which is changed. */
internal fun solve(matrix: Array<DoubleArray>): DoubleArray? {
    val size = matrix.size
    for (column in 0 until size) {
        val pivot = (column until size).maxBy { abs(matrix[it][column]) }
        if (abs(matrix[pivot][column]) < SINGULAR) return null
        matrix[pivot] = matrix[column].also { matrix[column] = matrix[pivot] }
        for (row in column + 1 until size) {
            val factor = matrix[row][column] / matrix[column][column]
            for (i in column..size) matrix[row][i] -= factor * matrix[column][i]
        }
    }
    val solution = DoubleArray(size)
    for (row in size - 1 downTo 0) {
        var rest = matrix[row][size]
        for (i in row + 1 until size) rest -= matrix[row][i] * solution[i]
        solution[row] = rest / matrix[row][row]
    }
    return solution
}
