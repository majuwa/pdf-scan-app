package de.majuwa.android.pdfscan.draft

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
)

/** Names the rendering of this page in [format]; equal keys give equal pictures. */
fun Page.renderKey(format: PageFormat): String =
    Json.encodeToString(RenderInput(photo, outline, quarterTurns, correction, reduceGlare, format, RENDERER_VERSION))
