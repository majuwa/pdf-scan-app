package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Quad

/** This page with [outline] for its first shot, or for the further shot in the file [shot]. */
fun Page.withOutline(
    shot: String?,
    outline: Quad,
): Page =
    if (shot == null) {
        copy(outline = outline)
    } else {
        copy(shots = shots.map { if (it.photo == shot) it.copy(outline = outline) else it })
    }

/**
 * Removes the further shot in the file [photo] from the page [id] and then that file, unless a page
 * still uses it. The first shot cannot be removed.
 */
suspend fun ScanSession.removeShot(
    id: String,
    photo: String,
) {
    edit { draft -> draft.update(id) { page -> page.copy(shots = page.shots.filterNot { it.photo == photo }) } }
    val used = draft()?.pages.orEmpty().any { photo in it.photos }
    // Only names that the app gave; a file that stays behind is removed after the next load.
    if (!used && isPlainName(photo)) photoFile(photo).delete()
}
