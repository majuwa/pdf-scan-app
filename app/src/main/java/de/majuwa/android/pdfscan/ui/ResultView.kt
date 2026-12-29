package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.activeRebuild
import de.majuwa.android.pdfscan.draft.losesPutBack
import de.majuwa.android.pdfscan.draft.retype
import de.majuwa.android.pdfscan.draft.toggleKept
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.rebuild.Fallback
import kotlinx.coroutines.awaitCancellation

private const val MAX_ZOOM = 6f

/** A pale tint behind each retyped word, on screen only. */
private val MARK = Color(0x40FFB300)

/**
 * The finished page as the PDF will show it, with what the correction did, and the switches of the
 * page. With filling or retyping on, the result can be compared with the original and zoomed, and
 * retyped words can be corrected.
 */
@Composable
internal fun ResultView(
    images: PageImages,
    page: Page,
    format: PageFormat,
    modifier: Modifier,
    update: ((Page) -> Page) -> Unit,
) {
    val on = page.activeRebuild(format) != null
    var original by rememberSaveable(page.id) { mutableStateOf(false) }
    var marked by rememberSaveable(page.id) { mutableStateOf(true) }
    val state by loaded(page to format) { images.preview(page, format) }
    // Loaded only with a switch on, so that nothing of an earlier switch is shown.
    val finishing = on || page.fillBackground
    // One after the other, so that two full pages are never in memory for the preview.
    val ready = state != Loaded.Busy
    val finishedState =
        if (finishing) {
            loaded(Triple(page, format, ready)) {
                if (ready) images.finished(page, format) else awaitCancellation()
            }.value
        } else {
            Loaded.Busy
        }
    val shown = (state as? Loaded.Done)?.value
    val finished = (finishedState as? Loaded.Done)?.value
    val typed = finished?.retype as? RetypePreview.Typed
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            val finishedShown = finishing && !original
            val busy = state == Loaded.Busy || (finishedShown && finishedState == Loaded.Busy)
            val words = typed?.words.takeIf { finishedShown }.orEmpty()
            val bitmap = finished?.bitmap?.takeIf { finishedShown } ?: shown?.bitmap
            Picture(page.id, busy, bitmap, words, marked) { update { current -> current.toggleKept(it.box) } }
        }
        Column(
            Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            shown?.let { ResultNotes(it, page.hasRoomForShot) }
            PageSwitches(page, format, on, update)
            finished?.let { FinishNotes(it, page, on, original) { value -> original = value } }
            fillFailureNote(page.fillBackground, on, finishedState)?.let { Note(stringResource(it)) }
            if (on) {
                RetypeControls(finishedState, marked, { marked = it }) { word -> update { it.toggleKept(word.box) } }
            }
        }
    }
}

/**
 * What to say when the filled page cannot be shown: the picture then is the unfilled one. With
 * retyping on, its own note says that the page could not be finished.
 */
internal fun fillFailureNote(
    fill: Boolean,
    retyping: Boolean,
    state: Loaded<FinishedImage>,
): Int? = R.string.fill_failed.takeIf { fill && !retyping && state == Loaded.Failed }

/** The choice to see the page as it was, and what filling did. */
@Composable
private fun FinishNotes(
    image: FinishedImage,
    page: Page,
    retyping: Boolean,
    original: Boolean,
    onOriginal: (Boolean) -> Unit,
) {
    if (retyping || image.filled > 0) {
        CompareChoice(original, if (retyping) R.string.retype_retyped else R.string.fill_filled, onOriginal)
    }
    if (page.fillBackground) FillNote(image)
}

@Composable
private fun PageSwitches(
    page: Page,
    format: PageFormat,
    retyping: Boolean,
    update: ((Page) -> Page) -> Unit,
) {
    SwitchRow(R.string.correct_colours, page.correction) { value -> update { it.copy(correction = value) } }
    SwitchRow(R.string.reduce_glare, page.reduceGlare) { value -> update { it.copy(reduceGlare = value) } }
    SwitchRow(R.string.fill_background, page.fillBackground) { value -> update { it.copy(fillBackground = value) } }
    SwitchRow(R.string.retype_text, retyping) { value -> update { it.retype(value, format) } }
    if (!retyping && page.rebuild != null) Note(stringResource(R.string.retype_outdated))
    if (!retyping && page.losesPutBack(format)) Note(stringResource(R.string.retype_put_back_lost))
}

/** Switches between the finished page and the page as it was. */
@Composable
private fun CompareChoice(
    original: Boolean,
    finished: Int,
    onOriginal: (Boolean) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp)) {
        listOf(false, true).forEachIndexed { index, value ->
            SegmentedButton(
                selected = original == value,
                onClick = { onOriginal(value) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) { Text(stringResource(if (value) R.string.retype_original else finished)) }
        }
    }
}

@Composable
private fun FillNote(image: FinishedImage) {
    Note(
        when {
            !image.textRead -> stringResource(R.string.fill_no_text)
            image.filled == 0 -> stringResource(R.string.fill_none)
            else -> stringResource(R.string.fill_count, image.filled)
        },
    )
}

@Composable
private fun Picture(
    page: String,
    busy: Boolean,
    bitmap: ImageBitmap?,
    words: List<List<PreviewWord>>,
    marked: Boolean,
    onTap: (PreviewWord) -> Unit,
) {
    when {
        busy -> {
            CircularProgressIndicator(Modifier.size(48.dp))
        }

        bitmap == null -> {
            Text(stringResource(R.string.photo_error), textAlign = TextAlign.Center)
        }

        else -> {
            ZoomablePage(page, bitmap, words, marked, stringResource(R.string.result_description), onTap)
        }
    }
}

/** What the correction and the shots did to the page. */
@Composable
private fun ResultNotes(
    image: PageImage,
    hasRoomForShot: Boolean,
) {
    Note(stringResource(correctionText(image.correction)))
    mergeLines(image.merge, image.glareLeft, hasRoomForShot).forEach { Note(it.text()) }
}

@Composable
private fun Note(text: String) {
    Text(text, modifier = Modifier.padding(horizontal = 16.dp), textAlign = TextAlign.Center)
}

@Composable
private fun RetypeControls(
    state: Loaded<FinishedImage>,
    marked: Boolean,
    onMarked: (Boolean) -> Unit,
    onToggle: (PreviewWord) -> Unit,
) {
    var listing by rememberSaveable { mutableStateOf(false) }
    when (val retype = (state as? Loaded.Done)?.value?.retype) {
        is RetypePreview.Fallen -> {
            Note(stringResource(fallbackText(retype.reason)))
        }

        is RetypePreview.Typed -> {
            SwitchRow(R.string.retype_mark, marked, onMarked)
            Note(stringResource(R.string.retype_counts, retype.retyped, retype.pictured))
            TextButton(onClick = { listing = true }) { Text(stringResource(R.string.retype_words)) }
            if (listing) WordList(retype.words, onToggle) { listing = false }
        }

        null -> {
            if (state == Loaded.Failed) Note(stringResource(R.string.retype_no_text))
        }
    }
}

/** The same as tapping a word on the page, for screen readers and small words. */
@Composable
private fun WordList(
    words: List<List<PreviewWord>>,
    onToggle: (PreviewWord) -> Unit,
    onDismiss: () -> Unit,
) {
    val lines = words.map { line -> line.filter { it.state != WordState.PICTURE } }.filter { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.retype_words)) },
        text = {
            LazyColumn {
                item { Text(stringResource(R.string.retype_words_hint)) }
                items(lines) { line ->
                    Column {
                        line.forEach { word ->
                            val label =
                                if (word.state == WordState.TYPED) R.string.retype_put_back else R.string.retype_again
                            TextButton(onClick = {
                                onToggle(word)
                                onDismiss()
                            }) { Text(stringResource(label, word.text)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.retype_close)) } },
    )
}

/** The page from 1x to 6x; a tap on a word that can be changed calls [onTap]. */
@Composable
private fun ZoomablePage(
    page: String,
    bitmap: ImageBitmap,
    words: List<List<PreviewWord>>,
    marked: Boolean,
    description: String,
    onTap: (PreviewWord) -> Unit,
) {
    var zoom by remember(page) { mutableFloatStateOf(1f) }
    var pan by remember(page) { mutableStateOf(Offset.Zero) }
    val transform =
        rememberTransformableState { _, zoomChange, panChange, _ ->
            zoom = (zoom * zoomChange).coerceIn(1f, MAX_ZOOM)
            pan = if (zoom == 1f) Offset.Zero else pan + panChange
        }
    val tap by rememberUpdatedState(onTap)
    val shownWords by rememberUpdatedState(words)
    Box(
        Modifier.fillMaxSize().transformable(transform),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    // The page cannot be moved out of sight.
                    val reachX = size.width * (zoom - 1) / 2
                    val reachY = size.height * (zoom - 1) / 2
                    translationX = pan.x.coerceIn(-reachX, reachX)
                    translationY = pan.y.coerceIn(-reachY, reachY)
                }.aspectRatio(bitmap.width.toFloat() / bitmap.height)
                // Inside the layer, so that the place is that on the page whatever the zoom.
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        val x = at.x.toDouble() / size.width
                        val y = at.y.toDouble() / size.height
                        tappedWord(shownWords, x, y)?.let(tap)
                    }
                },
        ) {
            Image(
                bitmap,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (marked) {
                Canvas(Modifier.fillMaxSize()) {
                    words.flatten().filter { it.state == WordState.TYPED }.forEach {
                        val box = it.box
                        drawRect(
                            MARK,
                            Offset((box.left * size.width).toFloat(), (box.top * size.height).toFloat()),
                            Size(
                                ((box.right - box.left) * size.width).toFloat(),
                                ((box.bottom - box.top) * size.height).toFloat(),
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun fallbackText(reason: Fallback): Int =
    when (reason) {
        Fallback.NO_PAPER -> R.string.retype_no_paper
        Fallback.NO_TEXT -> R.string.retype_no_text
        Fallback.NO_WORDS -> R.string.retype_no_words
        Fallback.PICTURES -> R.string.retype_pictures
    }

private fun correctionText(model: CorrectionModel?): Int =
    when (model) {
        CorrectionModel.CURVED, CorrectionModel.PLANE -> R.string.correction_uneven
        CorrectionModel.UNIFORM -> R.string.correction_uniform
        CorrectionModel.NONE -> R.string.correction_none
        null -> R.string.correction_off
    }
