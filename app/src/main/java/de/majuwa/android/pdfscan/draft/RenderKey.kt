package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.MERGE_VERSION
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.RENDERER_VERSION
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything that decides how the pixels of a page look. */
@Serializable
private data class RenderInput(
    val photo: String,
    val outline: Quad,
    val quarterTurns: Int,
    val correction: Boolean,
    val reduceGlare: Boolean,
    val format: PageFormat,
    val renderer: Int,
    // Left out of the text while they have these values, so that the keys of pages with one shot and
    // the readings stored for them stay as they were.
    val shots: List<Shot> = emptyList(),
    val merge: Int? = null,
)

/** Names the rendering of this page in [format]; equal keys give equal pictures. */
fun Page.renderKey(format: PageFormat): String =
    Json.encodeToString(
        RenderInput(
            photo,
            outline,
            quarterTurns,
            correction,
            reduceGlare,
            format,
            RENDERER_VERSION,
            shots,
            MERGE_VERSION.takeIf { shots.isNotEmpty() },
        ),
    )
