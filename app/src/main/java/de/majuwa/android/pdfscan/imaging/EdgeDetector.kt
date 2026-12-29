package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.hypot

/** Width of the frame of the photo from which the colour of the surface is taken. */
private const val FRAME = 3

/** The smallest difference from the surface colour (mean of the channels) that counts as page. */
private const val MIN_DIFFERENCE = 30

/** How much brighter than the surface the page has to be. */
private const val MIN_BRIGHTER = 30

/** Share of the frame, and of everything outside the page, that must look like the surface. */
private const val MIN_PLAIN_SHARE = 0.9

/** A smaller light area is often a box on a coloured page that fills the photo. */
private const val MIN_PAGE_SHARE = 0.5
private const val MAX_PAGE_SHARE = 0.95

/** The most colour, as largest minus smallest channel, that is taken for a surface and not a page. */
private const val MAX_SURFACE_CHROMA = 90

/** The difference from the surface that already may be a part of the page, above the surface's own. */
private const val MIN_PART_DIFFERENCE = 12
private const val PART_MARGIN = 6
private const val SURFACE_PERCENTILE = 0.95

/** Pixels around the page that are its blurred border and not a part of it. */
private const val RIM = 3

/** A connected part of this size next to the page, relative to it, means that the page is cut off. */
private const val MAX_PART_SHARE = 0.015

/** Places per edge where the border of the page is looked up, leaving out the corners. */
private const val SAMPLES = 64
private const val CORNER_MARGIN = 0.03

/** How far from the straight line the border is searched, in edge lengths. */
private const val SEARCH = 0.15

/** Largest distance of the border from an edge, as a share of the photo's long edge. */
private const val TOLERANCE = 0.007

/** Share of the places of an edge that must be within [TOLERANCE]. */
private const val MIN_FITTING = 0.9

/** Where a curved edge gets its points, and how near a place has to be to count for one. */
private val CURVE_POINTS = doubleArrayOf(0.125, 0.25, 0.5, 0.75, 0.875)
private const val NEARBY = 0.05

private const val LEVELS = 256

/**
 * Finds the outline of a light page on a darker, plain surface. It prefers to find nothing over a
 * wrong outline: the page has to lie completely inside the photo, and its border has to follow four
 * edges, of which only the top and the bottom one may be curved. A dark or coloured part of the page
 * at its border, or a second page, would be cut off, so then there is no outline either.
 *
 * It cannot tell a page from a large light box on a dull, dark page that fills the photo, or see a
 * part of the page that has the colour of the surface.
 */
object EdgeDetector {
    /** The long edge of the reduced photo that [detect] expects. */
    const val LONG_EDGE = 800

    /** The outline in the upright picture of [width] x [height] ARGB [pixels], or null when unsure. */
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Quad? {
        require(pixels.size == width * height) { "Size does not match the pixels" }
        if (width <= 4 * FRAME || height <= 4 * FRAME) return null
        val mask = pageMask(pixels, width, height) ?: return null
        return Border(mask, width, height).outline()
    }

    /** The pixels of the page, holes filled, or null when there is no clear page. */
    private fun pageMask(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): BooleanArray? {
        val frame =
            pixels.indices.filter {
                val x = it % width
                val y = it / width
                x < FRAME || x >= width - FRAME || y < FRAME || y >= height - FRAME
            }
        val surface =
            listOf(::red, ::green, ::blue).map { channel ->
                median(IntArray(frame.size) { channel(pixels[frame[it]]) })
            }
        val difference =
            IntArray(pixels.size) {
                val p = pixels[it]
                (abs(red(p) - surface[0]) + abs(green(p) - surface[1]) + abs(blue(p) - surface[2])) / 3
            }
        val threshold = maxOf(MIN_DIFFERENCE, otsu(difference))
        if (frame.count { difference[it] <= threshold } < MIN_PLAIN_SHARE * frame.size) return null

        val page = filled(largestRegion(BooleanArray(pixels.size) { difference[it] > threshold }, width), width)
        val inside = pixels.indices.filter { page[it] }
        val outside = pixels.indices.filter { !page[it] }
        val plausible =
            inside.size >= MIN_PAGE_SHARE * pixels.size &&
                inside.size <= MAX_PAGE_SHARE * pixels.size &&
                frame.none { page[it] } &&
                outside.count { difference[it] <= threshold } >= MIN_PLAIN_SHARE * outside.size &&
                surface.max() - surface.min() <= MAX_SURFACE_CHROMA &&
                medianLuma(pixels, inside) - medianLuma(pixels, outside) >= MIN_BRIGHTER
        if (!plausible) return null
        val own = IntArray(frame.size) { difference[frame[it]] }.apply { sort() }
        val part = maxOf(MIN_PART_DIFFERENCE, own[(SURFACE_PERCENTILE * own.lastIndex).toInt()] + PART_MARGIN)
        return page.takeIf { !isCutOff(page, difference, part, width, (MAX_PART_SHARE * inside.size).toInt()) }
    }

    /** Whether something next to [page], larger than [largest], differs from the surface. */
    private fun isCutOff(
        page: BooleanArray,
        difference: IntArray,
        threshold: Int,
        width: Int,
        largest: Int,
    ): Boolean {
        val near = grown(page, width, RIM)
        val other = BooleanArray(page.size) { !near[it] && difference[it] > threshold }
        val beside = grown(near, width, 1)
        val seen = BooleanArray(page.size)
        val queue = IntArray(page.size)
        return page.indices.any { start ->
            if (!other[start] || seen[start]) return@any false
            val size = flood(start, width, other, seen, queue, 0)
            size > largest && (0 until size).any { beside[queue[it]] }
        }
    }

    /** [region] with every pixel within [steps] of it, going along rows and columns. */
    private fun grown(
        region: BooleanArray,
        width: Int,
        steps: Int,
    ): BooleanArray {
        var result = region
        repeat(steps) {
            val from = result
            result =
                BooleanArray(from.size) {
                    from[it] ||
                        (it % width > 0 && from[it - 1]) ||
                        (it % width < width - 1 && from[it + 1]) ||
                        (it >= width && from[it - width]) ||
                        (it < from.size - width && from[it + width])
                }
        }
        return result
    }

    private fun medianLuma(
        pixels: IntArray,
        indices: List<Int>,
    ): Int {
        val values =
            IntArray(indices.size) {
                val p = pixels[indices[it]]
                (red(p) + 2 * green(p) + blue(p)) / 4
            }
        return median(values)
    }

    private fun median(values: IntArray): Int {
        if (values.isEmpty()) return 0
        values.sort()
        return values[values.size / 2]
    }

    /** The threshold that separates the values into two classes best (Otsu, 1979). */
    private fun otsu(values: IntArray): Int {
        val histogram = IntArray(LEVELS)
        values.forEach { histogram[it]++ }
        val sum = histogram.indices.sumOf { it.toDouble() * histogram[it] }
        var below = 0
        var sumBelow = 0.0
        var best = 0.0
        var threshold = 0
        for (level in 0 until LEVELS) {
            below += histogram[level]
            sumBelow += level.toDouble() * histogram[level]
            val above = values.size - below
            if (below == 0 || above == 0) continue
            val distance = sumBelow / below - (sum - sumBelow) / above
            val variance = below.toDouble() * above * distance * distance
            if (variance > best) {
                best = variance
                threshold = level
            }
        }
        return threshold
    }

    private fun largestRegion(
        set: BooleanArray,
        width: Int,
    ): BooleanArray {
        val seen = BooleanArray(set.size)
        val queue = IntArray(set.size)
        var best = IntArray(0)
        for (start in set.indices) {
            if (!set[start] || seen[start]) continue
            val size = flood(start, width, set, seen, queue, 0)
            if (size > best.size) best = queue.copyOf(size)
        }
        val region = BooleanArray(set.size)
        best.forEach { region[it] = true }
        return region
    }

    /** Everything that cannot be reached from the frame without crossing [region]. */
    private fun filled(
        region: BooleanArray,
        width: Int,
    ): BooleanArray {
        val free = BooleanArray(region.size) { !region[it] }
        val outside = BooleanArray(region.size)
        val queue = IntArray(region.size)
        val height = region.size / width
        var size = 0
        for (i in region.indices) {
            val x = i % width
            val y = i / width
            val onFrame = x == 0 || y == 0 || x == width - 1 || y == height - 1
            if (onFrame && free[i] && !outside[i]) size = flood(i, width, free, outside, queue, size)
        }
        return BooleanArray(region.size) { !outside[it] }
    }

    /** Marks everything in [set] that is connected to [start]; returns the new length of [queue]. */
    private fun flood(
        start: Int,
        width: Int,
        set: BooleanArray,
        seen: BooleanArray,
        queue: IntArray,
        from: Int,
    ): Int {
        var next = from
        var size = from

        fun add(index: Int) {
            if (set[index] && !seen[index]) {
                seen[index] = true
                queue[size++] = index
            }
        }
        add(start)
        while (next < size) {
            val i = queue[next++]
            if (i % width > 0) add(i - 1)
            if (i % width < width - 1) add(i + 1)
            if (i >= width) add(i - width)
            if (i < set.size - width) add(i + width)
        }
        return size
    }

    /** Turns the border of the page [mask] into an outline. */
    private class Border(
        private val mask: BooleanArray,
        private val width: Int,
        private val height: Int,
    ) {
        private val tolerance = TOLERANCE * maxOf(width, height)

        fun outline(): Quad? {
            val corners = corners()
            val straight = Quad.of(corners, List(Quad.SIDES) { emptyList() })
            if (!straight.isValid()) return null
            val bends = List(Quad.SIDES) { side -> bend(straight.edge(side), mayBend = side % 2 == 0) ?: return null }
            return Quad.of(corners, bends).takeIf { it.isValid() }
        }

        /** The outermost points of the page towards the four corners of the photo. */
        private fun corners(): List<Point> {
            // Per corner: the direction, and which corner of the pixel is the outer one.
            val directions = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)
            val best = IntArray(Quad.SIDES) { Int.MIN_VALUE }
            val found = MutableList(Quad.SIDES) { Point(0.0, 0.0) }
            for (i in mask.indices) {
                if (!mask[i]) continue
                val x = i % width
                val y = i / width
                directions.forEachIndexed { corner, (dx, dy) ->
                    val score = dx * x + dy * y
                    if (score > best[corner]) {
                        best[corner] = score
                        found[corner] =
                            Point((x + maxOf(dx, 0)).toDouble() / width, (y + maxOf(dy, 0)).toDouble() / height)
                    }
                }
            }
            return found
        }

        /** The points of one edge: none when it is straight, null when the border does not follow it. */
        private fun bend(
            chord: EdgeCurve,
            mayBend: Boolean,
        ): List<Point>? {
            val places =
                List(SAMPLES) {
                    crossing(chord, CORNER_MARGIN + (1 - 2 * CORNER_MARGIN) * it / (SAMPLES - 1))
                }.filterNotNull()
            if (places.size < MIN_FITTING * SAMPLES) return null
            if (fits(chord, chord, places)) return emptyList()
            if (!mayBend) return null

            val points =
                CURVE_POINTS.map { along ->
                    val near = places.filter { abs(it.along - along) <= NEARBY }.map { it.inward }.sorted()
                    if (near.isEmpty()) return null
                    chord.place(ChordPoint(along, near[near.size / 2]))
                }
            val curve = EdgeCurve(chord.place(ChordPoint(0.0, 0.0)), chord.place(ChordPoint(1.0, 0.0)), points)
            return points.takeIf { fits(chord, curve, places) }
        }

        private fun fits(
            chord: EdgeCurve,
            curve: EdgeCurve,
            places: List<ChordPoint>,
        ): Boolean {
            val fitting =
                places.count {
                    val border = chord.place(it)
                    val expected = curve.at(it.along)
                    hypot((border.x - expected.x) * width, (border.y - expected.y) * height) <= tolerance
                }
            return fitting >= MIN_FITTING * SAMPLES
        }

        /** Where the page ends when going outwards across the edge at [along], or null. */
        private fun crossing(
            chord: EdgeCurve,
            along: Double,
        ): ChordPoint? {
            val inner = chord.place(ChordPoint(along, SEARCH))
            val outer = chord.place(ChordPoint(along, -SEARCH))
            val x = (outer.x - inner.x) * width
            val y = (outer.y - inner.y) * height
            val steps = (2 * hypot(x, y)).toInt().coerceAtLeast(1)

            fun point(step: Int) =
                Point(inner.x + (outer.x - inner.x) * step / steps, inner.y + (outer.y - inner.y) * step / steps)

            fun isPage(point: Point): Boolean {
                val column = (point.x * width).toInt()
                val row = (point.y * height).toInt()
                val insidePhoto = point.x >= 0 && point.y >= 0 && column < width && row < height
                return insidePhoto && mask[row * width + column]
            }
            if (!isPage(inner)) return null
            val first = (1..steps).firstOrNull { !isPage(point(it)) } ?: return null
            // Half a step back from the first place outside.
            val last = point(first - 1)
            val next = point(first)
            return chord.relative(Point((last.x + next.x) / 2, (last.y + next.y) / 2))
        }
    }
}
