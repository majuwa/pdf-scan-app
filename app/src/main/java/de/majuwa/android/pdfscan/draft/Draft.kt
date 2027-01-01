package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.halves
import kotlinx.serialization.Serializable

/** How many shots a page can have, the first one included. */
const val MAX_SHOTS = 3

/**
 * A further photo of the same page, taken with other light. [outline] is null until one was found
 * or set; the alignment then starts with the outline of the first shot.
 */
@Serializable
data class Shot(
    val photo: String,
    val outline: Quad? = null,
)

/**
 * One page of the scan: the untouched photo and how to render it. [photo] is the name of the file
 * in the draft folder; two pages of one double page share it. [id] identifies the page. A new page
 * takes the name of its photo, as do the pages of drafts from before there were ids.
 * [shots] are further photos of the page; [photo] stays the first one.
 */
@Serializable
data class Page(
    val photo: String,
    val outline: Quad = Quad.DEFAULT,
    val quarterTurns: Int = 0,
    val correction: Boolean = true,
    val id: String = photo,
    val reduceGlare: Boolean = false,
    val shots: List<Shot> = emptyList(),
    /** The approval to retype this page, or null. It counts only while its key fits, see [activeRebuild]. */
    val rebuild: Rebuild? = null,
    /**
     * Whether glare on plain background is covered. It is applied after rendering, so it is not part
     * of the [renderKey].
     */
    val fillBackground: Boolean = false,
) {
    /** The files of all shots, the first one first. */
    val photos: List<String>
        get() = listOf(photo) + shots.map { it.photo }

    /** Whether a further shot can be added. */
    val hasRoomForShot: Boolean
        get() = photos.size < MAX_SHOTS

    /**
     * The left and right half of this page as it is shown, or null when it cannot be split into two
     * usable pages. The right half gets [newId].
     */
    fun halves(newId: String): Pair<Page, Page>? =
        outline.turned(quarterTurns).halves()?.let { (left, right) ->
            val first = left.turned(-quarterTurns)
            val second = right.turned(-quarterTurns)
            // What is stored has to be valid, not only what is shown.
            val halved = shots.map { it.halves(quarterTurns) }
            (
                // Nobody has seen the halves finished, so they start as page images.
                copy(outline = first, shots = halved.map { it.first }, rebuild = null, fillBackground = false) to
                    copy(
                        outline = second,
                        id = newId,
                        shots = halved.map { it.second },
                        rebuild = null,
                        fillBackground = false,
                    )
            ).takeIf { first.isValid() && second.isValid() }
        }
}

/** This shot for both halves of its page; an outline that cannot be split is dropped. */
private fun Shot.halves(quarterTurns: Int): Pair<Shot, Shot> {
    val halved =
        outline?.turned(quarterTurns)?.halves()?.let { (left, right) ->
            (left.turned(-quarterTurns) to right.turned(-quarterTurns))
                .takeIf { it.first.isValid() && it.second.isValid() }
        }
    return copy(outline = halved?.first) to copy(outline = halved?.second)
}

/**
 * One scan. [pendingCapture] names the photo that the camera app was asked to write. [name] is the
 * one the user gave, and [created] the time in epoch milliseconds, 0 when it is not known.
 */
@Serializable
data class Draft(
    val pages: List<Page> = emptyList(),
    val format: PageFormat = PageFormat.A4,
    val pendingCapture: String? = null,
    val version: Int = VERSION,
    val name: String? = null,
    val created: Long = 0,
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
        const val VERSION = 6
    }
}
