package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.rebuild.REBUILD_VERSION
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.OCR_VERSION
import kotlinx.serialization.Serializable

/**
 * The user's approval to retype a page as it was shown. [key] names that rendering, [keep] holds the
 * boxes of words whose picture the user put back.
 */
@Serializable
data class Rebuild(
    val key: String,
    val keep: List<Box> = emptyList(),
)

/** Everything that the preview of a retyped page depends on, except the words that were put back. */
fun Page.rebuildKey(format: PageFormat): String = "${renderKey(format)}|$OCR_VERSION|$REBUILD_VERSION"

/** The approval, or null when the page is not to be retyped or looks different from what was approved. */
fun Page.activeRebuild(format: PageFormat): Rebuild? = rebuild?.takeIf { it.key == rebuildKey(format) }

/** This page with retyping switched on for its present look, or off. Words that were put back stay. */
fun Page.retype(
    on: Boolean,
    format: PageFormat,
): Page = copy(rebuild = if (on) Rebuild(rebuildKey(format), rebuild?.keep.orEmpty()) else null)

/**
 * This page with the picture of the word at [box] put back, or, when it is, retyped again. A word is
 * put back when the centre of a stored box lies in its box.
 */
fun Page.toggleKept(box: Box): Page {
    val approval = rebuild ?: return this

    fun Box.holdsCentreOf(other: Box) =
        (other.left + other.right) / 2 in left..right && (other.top + other.bottom) / 2 in top..bottom
    val others = approval.keep.filterNot { box.holdsCentreOf(it) }
    val keep = if (others.size < approval.keep.size) others else approval.keep + box
    return copy(rebuild = approval.copy(keep = keep))
}
