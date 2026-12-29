package de.majuwa.android.pdfscan.text

import kotlinx.serialization.Serializable

/** Raised when recognition gives other results for the same picture. */
const val OCR_VERSION = 1

/** Raised when other glare areas are found in the same picture. */
const val GLARE_VERSION = 1

/** What the on-device recognition read on a page. */
@Serializable
data class Recognition(
    val version: Int,
    val text: PageText,
)

/** The areas of a page that lie under glare. */
@Serializable
data class GlareAreas(
    val version: Int,
    val areas: List<Box>,
)

/**
 * What is known about a rendered page. [renderKey] names the rendering; a reading of another one is
 * worth nothing. The parts have versions of their own, so that one can be renewed alone.
 */
@Serializable
data class PageReading(
    val renderKey: String,
    val recognition: Recognition? = null,
    val glare: GlareAreas? = null,
) {
    /** The text, unless it is missing or from another version of the recognition. */
    val currentText: PageText? get() = recognition?.takeIf { it.version == OCR_VERSION }?.text

    /** The glare areas, unless they are missing or from another version of the detection. */
    val currentGlare: List<Box>? get() = glare?.takeIf { it.version == GLARE_VERSION }?.areas
}
