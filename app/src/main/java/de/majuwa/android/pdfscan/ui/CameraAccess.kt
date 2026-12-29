package de.majuwa.android.pdfscan.ui

/** Whether the app may use the camera. */
enum class CameraAccess {
    GRANTED,

    /** Not granted, and Android would show its question again. */
    DENIED,

    /** Refused, and only the settings of the app can change that. */
    BLOCKED,
}

/** The access after the app looked whether the permission is [granted]. */
fun accessAfterCheck(
    current: CameraAccess,
    granted: Boolean,
): CameraAccess =
    when {
        granted -> CameraAccess.GRANTED
        current == CameraAccess.GRANTED -> CameraAccess.DENIED
        else -> current
    }

/**
 * The access after the answer to the question. [rationale] is what Android says about explaining the
 * permission: true when it may ask again.
 */
fun accessAfterRequest(
    granted: Boolean,
    rationale: Boolean,
): CameraAccess =
    when {
        granted -> CameraAccess.GRANTED
        rationale -> CameraAccess.DENIED
        else -> CameraAccess.BLOCKED
    }
