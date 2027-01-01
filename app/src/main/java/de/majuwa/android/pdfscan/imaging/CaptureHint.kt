package de.majuwa.android.pdfscan.imaging

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt
import de.majuwa.android.pdfscan.imaging.FrameThresholds as Limits

private const val CHECKS_TO_CHANGE = 2
private const val HALF_TURN = 180.0

/** What to tell before the shutter is pressed, the most important first. */
enum class CaptureHint {
    BLUR,
    GLARE,

    // Last on purpose: tilting the phone is also a way out of glare.
    TILT,
}

/**
 * How far the phone is from level, in degrees, from the direction of gravity in the axes of the
 * device. Null without a direction.
 */
fun tiltDegrees(
    x: Double,
    y: Double,
    z: Double,
): Double? {
    val length = sqrt(x * x + y * y + z * z)
    if (length == 0.0) return null
    return acos((abs(z) / length).coerceAtMost(1.0)) * HALF_TURN / Math.PI
}

fun isTilted(degrees: Double?): Boolean = degrees != null && degrees in Limits.MIN_TILT..Limits.MAX_TILT

/** One calm hint: a fault counts, and stops counting, only after two checks that agree. */
class HintFilter {
    private val active = BooleanArray(CaptureHint.entries.size)
    private val against = IntArray(CaptureHint.entries.size)

    fun update(
        blurred: Boolean,
        glare: Boolean,
        tilted: Boolean,
    ): CaptureHint? {
        val seen = booleanArrayOf(blurred, glare, tilted)
        for (hint in seen.indices) {
            against[hint] = if (seen[hint] == active[hint]) 0 else against[hint] + 1
            if (against[hint] == CHECKS_TO_CHANGE) {
                active[hint] = seen[hint]
                against[hint] = 0
            }
        }
        return CaptureHint.entries.firstOrNull { active[it.ordinal] }
    }
}
