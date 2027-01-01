package de.majuwa.android.pdfscan.imaging

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Size of the generated reference page. */
internal const val PAGE_WIDTH = 1448
internal const val PAGE_HEIGHT = 2048

private const val PHOTO_WIDTH = 1800
private const val PHOTO_HEIGHT = 2400
private const val PAPER = 200
private const val INK = 40
private const val TABLE = 60

/** Where the first shot shows the page. */
internal val FIRST_QUAD = Quad(Point(0.1, 0.08), Point(0.9, 0.09), Point(0.89, 0.91), Point(0.11, 0.92))

/** A page of words of random strokes in paragraphs, or, with [repeated], of one line over and over. */
internal class PrintedPage(
    seed: Int = 7,
    repeated: Boolean = false,
    blank: Boolean = false,
) {
    private val ink = BooleanArray(PAGE_WIDTH * PAGE_HEIGHT)

    init {
        var random = Random(seed)
        var line = 0
        var top = 100
        while (!blank && top < PAGE_HEIGHT - 140) {
            if (repeated) random = Random(seed)
            // A gap between paragraphs.
            if (!repeated && line % 7 == 6) top += 46
            var left = 100
            while (left < PAGE_WIDTH - 200) {
                val letters = random.nextInt(2, 9)
                repeat(letters) {
                    letter(random, left, top)
                    left += 17
                }
                left += 22
            }
            top += 40
            line++
        }
    }

    private fun letter(
        random: Random,
        left: Int,
        top: Int,
    ) {
        repeat(3) {
            val x = left + random.nextInt(0, 10)
            val y = top + random.nextInt(0, 16)
            val upright = random.nextBoolean()
            for (dy in 0 until if (upright) 10 else 4) {
                for (dx in 0 until if (upright) 4 else 11) {
                    ink[minOf(y + dy, PAGE_HEIGHT - 1) * PAGE_WIDTH + minOf(x + dx, PAGE_WIDTH - 1)] = true
                }
            }
        }
    }

    private fun value(
        x: Int,
        y: Int,
    ) = if (ink[y * PAGE_WIDTH + x]) INK else PAPER

    /** The brightness at a page position, or of the table beside the page. */
    fun at(
        u: Double,
        v: Double,
    ): Double {
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return TABLE.toDouble()
        val x = (u * PAGE_WIDTH - 0.5).coerceIn(0.0, PAGE_WIDTH - 1.001)
        val y = (v * PAGE_HEIGHT - 0.5).coerceIn(0.0, PAGE_HEIGHT - 1.001)
        val x0 = x.toInt()
        val y0 = y.toInt()
        val above = value(x0, y0) + (value(x0 + 1, y0) - value(x0, y0)) * (x - x0)
        val below = value(x0, y0 + 1) + (value(x0 + 1, y0 + 1) - value(x0, y0 + 1)) * (x - x0)
        return above + (below - above) * (y - y0)
    }

    /** The page as rendered from a first shot with [light] added. */
    fun reference(light: List<Spot> = emptyList()) =
        LumaPicture(
            ByteArray(PAGE_WIDTH * PAGE_HEIGHT) {
                val u = (it % PAGE_WIDTH + 0.5) / PAGE_WIDTH
                val v = (it / PAGE_WIDTH + 0.5) / PAGE_HEIGHT
                (at(u, v) + light.sumOf { spot -> spot.at(u, v) }).toInt().coerceIn(0, 255).toByte()
            },
            PAGE_WIDTH,
            PAGE_HEIGHT,
        )
}

/** A soft round spot of added light; [radius] is in page widths. */
internal class Spot(
    private val u: Double,
    private val v: Double,
    private val radius: Double = 0.12,
    private val light: Double = 130.0,
) {
    fun at(
        u: Double,
        v: Double,
    ): Double {
        val distance = hypot(u - this.u, (v - this.v) * PAGE_HEIGHT / PAGE_WIDTH) / radius
        return light * ((1 - distance) / 0.3).coerceIn(0.0, 1.0)
    }
}

/** A further photo of a page: seen through [quad], the paper bent by [bend] (share of the page). */
internal class FurtherShot(
    private val page: PrintedPage,
    private val quad: Quad = FIRST_QUAD,
    private val bend: Double = 0.0,
    private val spots: List<Spot> = emptyList(),
    private val noise: Int = 3,
    private val warp: (u: Double, v: Double) -> Double = { _, _ -> 0.0 },
) {
    val photo: LumaPicture by lazy {
        val plane = Homography(quad)
        val random = Random(11)
        val values =
            ByteArray(PHOTO_WIDTH * PHOTO_HEIGHT) {
                val place =
                    plane.inverse(
                        (it % PHOTO_WIDTH + 0.5) / PHOTO_WIDTH,
                        (it / PHOTO_WIDTH + 0.5) / PHOTO_HEIGHT,
                    )
                val shift = bend * sin(PI * place.y)
                val value =
                    page.at(place.x + shift + warp(place.x, place.y), place.y + shift) +
                        spots.sumOf { spot -> spot.at(place.x, place.y) }
                (value.toInt() + random.nextInt(-noise, noise + 1)).coerceIn(0, 255).toByte()
            }
        LumaPicture(values, PHOTO_WIDTH, PHOTO_HEIGHT)
    }

    /** Where the page position [u], [v] of the print really is in the photo. */
    fun truth(
        u: Double,
        v: Double,
    ): Point {
        var y = v
        var x = u
        repeat(8) {
            val shift = bend * sin(PI * y)
            x = u - shift
            y = v - shift
        }
        val out = DoubleArray(2)
        Homography(quad).map(x, y, out)
        return Point(out[0], out[1])
    }
}

/** The grey analysis pixels of a picture of the page, at a quarter of the reference. */
internal fun analysisPixels(value: (u: Double, v: Double) -> Double): IntArray =
    IntArray(ANALYSIS_WIDTH * ANALYSIS_HEIGHT) {
        val level = value((it % ANALYSIS_WIDTH + 0.5) / ANALYSIS_WIDTH, (it / ANALYSIS_WIDTH + 0.5) / ANALYSIS_HEIGHT)
        val grey = level.toInt().coerceIn(0, 255)
        opaque(grey, grey, grey)
    }

internal const val ANALYSIS_WIDTH = 724
internal const val ANALYSIS_HEIGHT = 1024

internal fun glareOf(pixels: IntArray): GlareMask = GlareDetector.detect(pixels, ANALYSIS_WIDTH, ANALYSIS_HEIGHT)

/** The analysis pixels of [photo] through [map]. */
internal fun through(
    photo: LumaPicture,
    map: PageMap,
): IntArray {
    val out = DoubleArray(2)
    return analysisPixels { u, v ->
        map.map(u, v, out)
        photo.sample(out[0] * photo.width - 0.5, out[1] * photo.height - 0.5)
    }
}

/**
 * The largest distance between [map] and the truth where the page has print, in pixels of the
 * reference page. In the margins there is nothing to align to.
 */
internal fun error(
    map: PageMap,
    shot: FurtherShot,
): Double {
    val out = DoubleArray(2)
    var worst = 0.0
    // Pixels of the page per fraction of the photo, about.
    val scaleX = PAGE_WIDTH / (FIRST_QUAD.topRight.x - FIRST_QUAD.topLeft.x)
    val scaleY = PAGE_HEIGHT / (FIRST_QUAD.bottomLeft.y - FIRST_QUAD.topLeft.y)
    for (row in 2..18) {
        for (column in 2..18) {
            map.map(column / 20.0, row / 20.0, out)
            val truth = shot.truth(column / 20.0, row / 20.0)
            worst = maxOf(worst, hypot((out[0] - truth.x) * scaleX, (out[1] - truth.y) * scaleY))
        }
    }
    return worst
}

internal fun align(
    page: PrintedPage,
    shot: FurtherShot,
    firstLight: List<Spot> = emptyList(),
): ShotAlignment {
    val glare = glareOf(analysisPixels { u, v -> page.at(u, v) + firstLight.sumOf { it.at(u, v) } })
    return ShotAligner(
        AlignmentInput(page.reference(firstLight), shot.photo, Homography(FIRST_QUAD), glare) {
            glareOf(through(shot.photo, it))
        },
    ).align()
}

/** [FIRST_QUAD] shifted by [dx], [dy], turned by [degrees] and scaled about its centre by [scale]. */
internal fun moved(
    dx: Double = 0.0,
    dy: Double = 0.0,
    degrees: Double = 0.0,
    scale: Double = 1.0,
): Quad {
    val angle = degrees * PI / 180
    val corners =
        FIRST_QUAD.corners.map {
            // In photo pixels, so that the turn is a turn.
            val x = (it.x - 0.5) * PHOTO_WIDTH * scale
            val y = (it.y - 0.5) * PHOTO_HEIGHT * scale
            val turnedX = x * kotlin.math.cos(angle) - y * sin(angle)
            val turnedY = x * sin(angle) + y * kotlin.math.cos(angle)
            Point(turnedX / PHOTO_WIDTH + 0.5 + dx, turnedY / PHOTO_HEIGHT + 0.5 + dy)
        }
    return Quad(corners[0], corners[1], corners[2], corners[3])
}
