package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import kotlinx.serialization.Serializable

/**
 * One page of the scan: the untouched photo and how to render it. [photo] is the name of the file
 * in the draft folder and identifies the page.
 */
@Serializable
data class Page(
    val photo: String,
    val outline: Quad = Quad.DEFAULT,
    val quarterTurns: Int = 0,
    val correction: Boolean = true,
)

/** The current scan. [pendingCapture] names the photo that the camera app was asked to write. */
@Serializable
data class Draft(
    val pages: List<Page> = emptyList(),
    val format: PageFormat = PageFormat.A4,
    val pendingCapture: String? = null,
    val version: Int = VERSION,
) {
    /** Appends [page] as the last page. */
    fun add(page: Page): Draft = copy(pages = pages + page)

    /**
     * Moves the page of [photo] by [offset] positions, negative towards the start. It stops at the
     * first and the last position.
     */
    fun move(
        photo: String,
        offset: Int,
    ): Draft {
        val from = pages.indexOfFirst { it.photo == photo }
        if (from < 0) return this
        val to = (from + offset).coerceIn(0, pages.lastIndex)
        val moved = pages.toMutableList()
        moved.add(to, moved.removeAt(from))
        return copy(pages = moved)
    }

    /** Removes the page of [photo]; the file is not touched. */
    fun delete(photo: String): Draft = copy(pages = pages.filterNot { it.photo == photo })

    /** Replaces the page of [photo] with the result of [change]. */
    fun update(
        photo: String,
        change: (Page) -> Page,
    ): Draft = copy(pages = pages.map { if (it.photo == photo) change(it) else it })

    companion object {
        /** Version of the stored format. */
        const val VERSION = 1
    }
}
