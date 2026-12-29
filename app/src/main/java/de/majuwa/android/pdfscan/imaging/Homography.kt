package de.majuwa.android.pdfscan.imaging

/**
 * The perspective transform that takes the unit square onto a convex [Quad]
 * (closed form after Heckbert, "Fundamentals of Texture Mapping", 1989).
 */
class Homography(
    quad: Quad,
) : PageMap {
    private val a: Double
    private val b: Double
    private val c: Double = quad.topLeft.x
    private val d: Double
    private val e: Double
    private val f: Double = quad.topLeft.y
    private val g: Double
    private val h: Double

    init {
        val p0 = quad.topLeft
        val p1 = quad.topRight
        val p2 = quad.bottomRight
        val p3 = quad.bottomLeft
        val dx1 = p1.x - p2.x
        val dx2 = p3.x - p2.x
        val dx3 = p0.x - p1.x + p2.x - p3.x
        val dy1 = p1.y - p2.y
        val dy2 = p3.y - p2.y
        val dy3 = p0.y - p1.y + p2.y - p3.y
        // Zero only for three corners on a line, which a valid outline excludes.
        val determinant = dx1 * dy2 - dx2 * dy1
        require(determinant != 0.0) { "Degenerate outline" }
        g = (dx3 * dy2 - dx2 * dy3) / determinant
        h = (dx1 * dy3 - dx3 * dy1) / determinant
        a = p1.x - p0.x + g * p1.x
        b = p3.x - p0.x + h * p3.x
        d = p1.y - p0.y + g * p1.y
        e = p3.y - p0.y + h * p3.y
    }

    override fun map(
        u: Double,
        v: Double,
        out: DoubleArray,
    ) {
        val w = g * u + h * v + 1
        out[0] = (a * u + b * v + c) / w
        out[1] = (d * u + e * v + f) / w
    }

    /** The reverse of [map]: the place in the unit square of the photo position [x], [y]. */
    fun inverse(
        x: Double,
        y: Double,
    ): Point {
        val w = (d * h - e * g) * x + (b * g - a * h) * y + (a * e - b * d)
        return Point(
            ((e - f * h) * x + (c * h - b) * y + (b * f - c * e)) / w,
            ((f * g - d) * x + (a - c * g) * y + (c * d - a * f)) / w,
        )
    }
}
