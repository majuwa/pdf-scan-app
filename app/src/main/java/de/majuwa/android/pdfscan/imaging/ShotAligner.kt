package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import de.majuwa.android.pdfscan.imaging.MergeThresholds as Limits

/** How well a further shot lies on the first one. */
enum class MatchLevel {
    /** It may show another page; it is never used. */
    NOT_MATCHED,

    /** The same page, good enough to cut it out, not to put its pixels next to those of another. */
    ROUGH,

    /** Verified: areas of it can replace areas of another shot. */
    EXACT,
}

/** A textured block of the page at its centre [u], [v], and whether the shot shows it in place. */
class CheckedBlock(
    val u: Double,
    val v: Double,
    val verified: Boolean,
)

class ShotAlignment(
    val level: MatchLevel,
    val map: PageMap,
    val blocks: List<CheckedBlock> = emptyList(),
)

/**
 * What a further shot is aligned from. [reference] is the page rendered from the first shot without
 * any correction, [photo] the whole upright photo of the further shot, [start] a first guess of the
 * map from the page into it. [glare] are the glare areas of the first shot, [glareThrough] those of
 * the further shot when it is rendered through a map.
 */
class AlignmentInput(
    val reference: LumaPicture,
    val photo: LumaPicture,
    val start: PageMap,
    val glare: GlareMask,
    val glareThrough: (PageMap) -> GlareMask,
)

private const val COARSE = 3
private const val MIDDLE = 2
private const val FINE = 1
private const val FULL = 0

private val LEVELS =
    mapOf(
        COARSE to Blocks(size = 16, step = 12, search = 26),
        MIDDLE to Blocks(size = 32, step = 24, search = 6),
        FINE to Blocks(size = 48, step = 32, search = 6),
        FULL to Blocks(size = 64, step = 64, search = 4),
    )

/** Inlier limits of the transform in pixels of the level. */
private const val COARSE_LIMIT = 2.0
private const val MIDDLE_LIMIT = 2.0
private const val FINE_LIMIT = 4.0

/**
 * Aligns a further shot with the first one, from coarse to fine: a perspective correction of the
 * start map, then small smooth offsets, then a check of every textured block.
 */
class ShotAligner(
    private val input: AlignmentInput,
    private val check: () -> Unit = {},
) {
    private val references = pyramid(input.reference)
    private val photos = pyramid(input.photo)

    /**
     * The best alignment from [ShotAligner]'s start or one of [others], and, when none of them
     * matches, from each turned by quarters: the outline of a further shot can be that of more than
     * the page, and its photo can be turned against the first one.
     */
    fun alignFrom(others: List<PageMap>): ShotAlignment {
        val starts = listOf(input.start) + others
        var best = align(input.start)
        for (start in others) {
            if (best.level == MatchLevel.EXACT) return best
            best = better(best, align(start))
        }
        for (turns in 1..<Quad.SIDES) {
            for (start in starts) {
                if (best.level != MatchLevel.NOT_MATCHED) return best
                best = better(best, align(start.turned(turns)))
            }
        }
        return best
    }

    private fun better(
        first: ShotAlignment,
        second: ShotAlignment,
    ): ShotAlignment {
        fun verified(of: ShotAlignment) = of.blocks.count { it.verified }
        val order = compareBy<ShotAlignment> { it.level }.thenBy { verified(it) }
        return if (order.compare(second, first) > 0) second else first
    }

    fun align(from: PageMap = input.start): ShotAlignment {
        val start = ShotMap(from.extended(), input.photo.width, input.photo.height)
        val found =
            corrected(start, COARSE, COARSE_LIMIT, Limits.COARSE_INLIERS, Limits.COARSE_SHARE)
                ?.let { corrected(it, MIDDLE, MIDDLE_LIMIT, Limits.MIDDLE_INLIERS, Limits.MIDDLE_SHARE) }
                ?.takeIf(::keepsShape)
        return if (found == null) ShotAlignment(MatchLevel.NOT_MATCHED, start) else refined(found)
    }

    private fun refined(found: ShotMap): ShotAlignment {
        val glare = listOf(input.glare, input.glareThrough(found))
        var map = corrected(found, FINE, FINE_LIMIT, 0, 0.0, glare)?.takeIf(::keepsShape) ?: found
        for (level in listOf(FINE, FULL)) map = map.moved(offsets(map, level, matches(map, level, glare)))
        val blocks = checked(map, glare)
        return ShotAlignment(if (isExact(blocks)) MatchLevel.EXACT else MatchLevel.ROUGH, map, blocks)
    }

    /** The blocks of the level, without those that touch glare in either shot. */
    private fun matches(
        map: ShotMap,
        level: Int,
        glare: List<GlareMask> = emptyList(),
    ): List<BlockMatch> {
        check()
        val reference = references[level]
        val blocks = LEVELS.getValue(level)
        val picture = warped(map, reference, blocks.search)
        return matchBlocks(reference, picture, blocks, check) { x, y ->
            glare.any { it.touches(rect(reference, x, y, blocks.size)) }
        }
    }

    /** The shot as [map] sees it, on the pixel grid of [reference] with [margin] around it. */
    private fun warped(
        map: ShotMap,
        reference: LumaPicture,
        margin: Int,
    ): LumaPicture {
        val width = reference.width + 2 * margin
        val height = reference.height + 2 * margin
        // The smallest picture with at least one pixel per page pixel, so that nothing aliases.
        val density = density(map, reference)
        var index = 0
        while (index < photos.lastIndex && density / (2 shl index) >= 1) index++
        val photo = photos[index]
        val out = ByteArray(width * height)
        val point = DoubleArray(2)
        for (y in 0 until height) {
            check()
            val v = (y - margin + 0.5) / reference.height
            for (x in 0 until width) {
                map.map((x - margin + 0.5) / reference.width, v, point)
                val value = photo.sample(point[0] * photo.width - 0.5, point[1] * photo.height - 0.5)
                out[y * width + x] = (value + 0.5).toInt().toByte()
            }
        }
        return LumaPicture(out, width, height)
    }

    /** Photo pixels per pixel of [reference], at the middle of the page. */
    private fun density(
        map: ShotMap,
        reference: LumaPicture,
    ): Double {
        val across = distance(pixel(map, 0.25, 0.5), pixel(map, 0.75, 0.5)) / (reference.width / 2.0)
        val down = distance(pixel(map, 0.5, 0.25), pixel(map, 0.5, 0.75)) / (reference.height / 2.0)
        return minOf(across, down)
    }

    private fun pixel(
        map: PageMap,
        u: Double,
        v: Double,
    ): Point {
        val out = DoubleArray(2)
        map.map(u, v, out)
        return Point(out[0] * input.photo.width, out[1] * input.photo.height)
    }

    /** [map] with the perspective correction that the blocks of [level] agree on, or null. */
    private fun corrected(
        map: ShotMap,
        level: Int,
        limit: Double,
        least: Int,
        share: Double,
        glare: List<GlareMask> = emptyList(),
    ): ShotMap? {
        val reference = references[level]
        val size = LEVELS.getValue(level).size
        val matched = matches(map, level, glare).filter { it.matched }
        val from = matched.map { pixel(map, centre(it.x, size, reference.width), centre(it.y, size, reference.height)) }
        val to =
            matched.map {
                pixel(
                    map,
                    centre(it.x, size, reference.width) + it.dx / reference.width,
                    centre(it.y, size, reference.height) + it.dy / reference.height,
                )
            }
        val fit = robustProjective(from, to, limit * density(map, reference)) ?: return null
        return map.corrected(fit.transform).takeIf { fit.inliers >= least && fit.inliers >= share * matched.size }
    }

    /** Whether the four corners of the page still make a convex shape in clockwise order. */
    private fun keepsShape(map: ShotMap): Boolean {
        val corners = listOf(pixel(map, 0.0, 0.0), pixel(map, 1.0, 0.0), pixel(map, 1.0, 1.0), pixel(map, 0.0, 1.0))
        return corners.indices.all {
            val a = corners[it]
            val b = corners[(it + 1) % corners.size]
            val c = corners[(it + 2) % corners.size]
            (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 0
        }
    }

    /** The offsets that are left, from the blocks that agree with their neighbours. */
    private fun offsets(
        map: ShotMap,
        level: Int,
        matches: List<BlockMatch>,
    ): OffsetGrid {
        val reference = references[level]
        val blocks = LEVELS.getValue(level)
        val matched = matches.filter { it.matched }
        val reach = blocks.step * 3 / 2
        val agreeing =
            matched.filter { one ->
                val near = matched.filter { it !== one && abs(it.x - one.x) <= reach && abs(it.y - one.y) <= reach }
                near.size >= 2 &&
                    abs(one.dx - near.map { it.dx }.toDoubleArray().median()) <= Limits.NEIGHBOUR_DISTANCE &&
                    abs(one.dy - near.map { it.dy }.toDoubleArray().median()) <= Limits.NEIGHBOUR_DISTANCE
            }
        val places =
            agreeing.map {
                val u = centre(it.x, blocks.size, reference.width)
                val v = centre(it.y, blocks.size, reference.height)
                val here = pixel(map, u, v)
                val there = pixel(map, u + it.dx / reference.width, v + it.dy / reference.height)
                Offset(u, v, there.x - here.x, there.y - here.y)
            }
        val most =
            Limits.MAX_OFFSET * max(input.reference.width, input.reference.height) * density(map, input.reference)
        return grid(places, most)
    }

    private fun checked(
        map: ShotMap,
        glare: List<GlareMask>,
    ): List<CheckedBlock> {
        val reference = references[FULL]
        val size = LEVELS.getValue(FULL).size
        return matches(map, FULL, glare)
            .filter { inPhoto(map, rect(reference, it.x, it.y, size)) }
            .map {
                CheckedBlock(centre(it.x, size, reference.width), centre(it.y, size, reference.height), it.verified)
            }
    }

    private fun inPhoto(
        map: ShotMap,
        area: PageRect,
    ): Boolean {
        val out = DoubleArray(2)
        return listOf(
            area.left to area.top,
            area.right to area.top,
            area.right to area.bottom,
            area.left to area.bottom,
        ).all { (u, v) ->
            map.map(u, v, out)
            out[0] in 0.0..1.0 && out[1] in 0.0..1.0
        }
    }

    private fun isExact(blocks: List<CheckedBlock>): Boolean {
        val verified = blocks.count { it.verified }
        val quarters = blocks.groupBy { (it.u < 0.5) to (it.v < 0.5) }.values
        return verified >= Limits.EXACT_BLOCKS &&
            verified >= Limits.EXACT_SHARE * blocks.size &&
            quarters.all { quarter ->
                quarter.size < Limits.QUARTER_BLOCKS ||
                    quarter.count { it.verified } >= Limits.QUARTER_SHARE * quarter.size
            }
    }
}

private class Offset(
    val u: Double,
    val v: Double,
    val x: Double,
    val y: Double,
)

/** Gaussian weights with the width of one cell, drawn towards no offset where there are no blocks. */
private fun grid(
    places: List<Offset>,
    most: Double,
): OffsetGrid {
    val xs = DoubleArray(OffsetGrid.COLUMNS * OffsetGrid.ROWS)
    val ys = DoubleArray(xs.size)
    for (node in xs.indices) {
        val column = node % OffsetGrid.COLUMNS
        val row = node / OffsetGrid.COLUMNS
        var total = Limits.GRID_PRIOR
        var x = 0.0
        var y = 0.0
        for (place in places) {
            val dx = place.u * (OffsetGrid.COLUMNS - 1) - column
            val dy = place.v * (OffsetGrid.ROWS - 1) - row
            val weight = exp(-(dx * dx + dy * dy) / 2)
            total += weight
            x += weight * place.x
            y += weight * place.y
        }
        val length = hypot(x / total, y / total)
        val scale = if (length > most) most / length else 1.0
        xs[node] = x / total * scale
        ys[node] = y / total * scale
    }
    return OffsetGrid(xs, ys)
}

private fun distance(
    a: Point,
    b: Point,
) = hypot(b.x - a.x, b.y - a.y)

private fun centre(
    start: Int,
    size: Int,
    length: Int,
) = (start + size / 2.0) / length

private fun rect(
    picture: LumaPicture,
    x: Int,
    y: Int,
    size: Int,
) = PageRect(
    x.toDouble() / picture.width,
    y.toDouble() / picture.height,
    (x + size).toDouble() / picture.width,
    (y + size).toDouble() / picture.height,
)

/** The picture and its halves, the full one first. */
private fun pyramid(picture: LumaPicture): List<LumaPicture> = generateSequence(picture) { it.half() }.take(4).toList()

/** Whether a tile under glare overlaps [area]. */
private fun GlareMask.touches(area: PageRect): Boolean =
    (0 until rows).any { row ->
        yEdge(row) < area.bottom &&
            yEdge(row + 1) > area.top &&
            (0 until columns).any {
                tiles[row * columns + it] && xEdge(it) < area.right && xEdge(it + 1) > area.left
            }
    }
