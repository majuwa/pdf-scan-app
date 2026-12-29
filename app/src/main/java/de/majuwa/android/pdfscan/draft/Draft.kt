package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.halves
import kotlinx.serialization.Serializable

/**
 * One page of the scan: the untouched photo and how to render it. [photo] is the name of the file
 * in the draft folder; two pages of one double page share it. [id] identifies the page. A new page
 * takes the name of its photo, as do the pages of drafts from before there were ids.
 */
@Serializable
data class Page(
    val photo: String,
    val outline: Quad = Quad.DEFAULT,
    val quarterTurns: Int = 0,
    val correction: Boolean = true,
    val id: String = photo,
    val reduceGlare: Boolean = false,
) {
    /**
     * The left and right half of this page as it is shown, or null when it cannot be split into two
     * usable pages. The right half gets [newId].
     */
    fun halves(newId: String): Pair<Page, Page>? =
        outline.turned(quarterTurns).halves()?.let { (left, right) ->
            val first = left.turned(-quarterTurns)
            val second = right.turned(-quarterTurns)
            // What is stored has to be valid, not only what is shown.
            (copy(outline = first) to copy(outline = second, id = newId))
                .takeIf { first.isValid() && second.isValid() }
        }
}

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
     * Moves the page [id] by [offset] positions, negative towards the start. It stops at the
     * first and the last position.
     */
    fun move(
        id: String,
        offset: Int,
    ): Draft {
        val from = pages.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = (from + offset).coerceIn(0, pages.lastIndex)
        val moved = pages.toMutableList()
        moved.add(to, moved.removeAt(from))
        return copy(pages = moved)
    }

    /** Removes the page [id]; no file is touched. */
    fun delete(id: String): Draft = copy(pages = pages.filterNot { it.id == id })

    /** Replaces the page [id] with the result of [change]. */
    fun update(
        id: String,
        change: (Page) -> Page,
    ): Draft = copy(pages = pages.map { if (it.id == id) change(it) else it })

    /** Replaces the page [id] with its two halves, the right one with [newId]. */
    fun split(
        id: String,
        newId: String,
    ): Draft =
        copy(
            pages = pages.flatMap { page -> page.takeIf { it.id == id }?.halves(newId)?.toList() ?: listOf(page) },
        )

    companion object {
        /** Version of the stored format. */
        const val VERSION = 2
    }
}
