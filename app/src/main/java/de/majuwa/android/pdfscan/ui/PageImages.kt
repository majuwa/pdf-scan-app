package de.majuwa.android.pdfscan.ui

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.MergeSummary
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.rebuild.Fallback
import de.majuwa.android.pdfscan.rebuild.RebuildResult
import de.majuwa.android.pdfscan.render.PageFinisher
import de.majuwa.android.pdfscan.render.PageRenderer
import de.majuwa.android.pdfscan.render.RenderBusyException
import de.majuwa.android.pdfscan.render.drawRetyped
import de.majuwa.android.pdfscan.render.retryWhenBusy
import de.majuwa.android.pdfscan.render.scaledDown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val THUMBNAIL_EDGE = 360
private const val PREVIEW_EDGE = 2048
private const val PHOTO_EDGE = 2048
private const val CACHE_BYTES = 24 * 1024 * 1024

/**
 * A rendered page on screen. [correction] is null when correction is switched off, [merge] when the
 * page has one shot. [glareLeft] when the finished page still has glare.
 */
class PageImage(
    val bitmap: ImageBitmap,
    val correction: CorrectionModel?,
    val merge: MergeSummary? = null,
    val glareLeft: Boolean = false,
)

/** The preview of a page with filling or retyping switched on. */
class FinishedImage(
    val bitmap: ImageBitmap,
    /** How many areas are filled. */
    val filled: Int,
    /** False when the text is unknown, so that nothing can be filled. */
    val textRead: Boolean,
    /** What became of retyping, or null when it is off. */
    val retype: RetypePreview?,
)

sealed interface RetypePreview {
    /** It stays the page image. */
    data class Fallen(
        val reason: Fallback,
    ) : RetypePreview

    data class Typed(
        val words: List<List<PreviewWord>>,
        val retyped: Int,
        val pictured: Int,
    ) : RetypePreview
}

/** The thumbnails of all scans. Photo names are unique, so pages of two scans never share one. */
class ThumbnailCache : LruCache<Pair<Page, PageFormat>, PageImage>(CACHE_BYTES) {
    override fun sizeOf(
        key: Pair<Page, PageFormat>,
        value: PageImage,
    ): Int = value.bitmap.width * value.bitmap.height * Int.SIZE_BYTES
}

/**
 * The pictures of one scan that the UI shows, all from the app's own renderer. Null means that it
 * cannot be shown.
 */
class PageImages(
    private val renderer: PageRenderer,
    private val photoFile: (String) -> File,
    private val thumbnails: ThumbnailCache = ThumbnailCache(),
    private val finisher: PageFinisher? = null,
) {
    fun cachedThumbnail(
        page: Page,
        format: PageFormat,
    ): PageImage? = thumbnails[page to format]

    suspend fun thumbnail(
        page: Page,
        format: PageFormat,
    ): PageImage? =
        cachedThumbnail(page, format)
            // A busy renderer is waited for again: nothing else asks for a thumbnail that is on screen.
            ?: orNull { retryWhenBusy { rendered(page, format, THUMBNAIL_EDGE) } }
                ?.also { thumbnails.put(page to format, it) }

    suspend fun preview(
        page: Page,
        format: PageFormat,
    ): PageImage? = render(page, format, PREVIEW_EDGE)

    /** The page filled and retyped as the export writes it. */
    suspend fun finished(
        page: Page,
        format: PageFormat,
    ): FinishedImage? {
        val finisher = finisher ?: return null
        return orNull {
            val finished = finisher.finish(page, format)
            var bitmap = finished.rendered.bitmap
            var shown = false
            try {
                val retype =
                    when (val result = finished.result) {
                        null -> {
                            null
                        }

                        is RebuildResult.PageImage -> {
                            RetypePreview.Fallen(result.reason)
                        }

                        is RebuildResult.Retyped -> {
                            withContext(Dispatchers.Default) { drawRetyped(bitmap, result.set) }
                            RetypePreview.Typed(
                                previewWords(result.set, page.rebuild?.keep.orEmpty()),
                                result.retyped,
                                result.pictured,
                            )
                        }
                    }
                bitmap = withContext(Dispatchers.Default) { scaledDown(bitmap, PREVIEW_EDGE) }
                val image = FinishedImage(bitmap.asImageBitmap(), finished.filled, finished.text != null, retype)
                shown = true
                image
            } finally {
                // A cancelled preview does not leave up to 48 MB behind.
                if (!shown) bitmap.recycle()
            }
        }
    }

    /** The upright photo without outline or correction. */
    suspend fun photo(name: String): ImageBitmap? =
        orNull { renderer.photo(photoFile(name), PHOTO_EDGE).asImageBitmap() }

    private suspend fun render(
        page: Page,
        format: PageFormat,
        maxEdge: Int,
    ): PageImage? = orNull { rendered(page, format, maxEdge) }

    private suspend fun rendered(
        page: Page,
        format: PageFormat,
        maxEdge: Int,
    ): PageImage {
        val rendered = renderer.render(photoFile(page.photo), page, format, maxEdge)
        return PageImage(
            rendered.bitmap.asImageBitmap(),
            rendered.paper?.model,
            rendered.merge,
            rendered.glare.areas().isNotEmpty(),
        )
    }

    private suspend fun <T> orNull(block: suspend () -> T): T? =
        try {
            block()
        } catch (ignored: IOException) {
            null
        } catch (ignored: RenderBusyException) {
            null
        }
}
