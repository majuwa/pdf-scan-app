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
import de.majuwa.android.pdfscan.draft.retype
import de.majuwa.android.pdfscan.draft.toggleKept
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.rebuild.Fallback

private const val MAX_ZOOM = 6f

/** A pale tint behind each retyped word, on screen only. */
private val MARK = Color(0x40FFB300)

/**
 * The finished page as the PDF will show it, with what the correction did, and the switches of the
 * page. With retyping on, the retyped page can be compared with the original, zoomed and corrected.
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
    // Loaded only with retyping on, so that nothing of an earlier switch is shown.
    val typedState = if (on) loaded(page to format) { images.retyped(page, format) }.value else Loaded.Busy
    val shown = (state as? Loaded.Done)?.value
    val typed = (typedState as? Loaded.Done)?.value as? RetypedImage.Typed
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            val retypedShown = on && !original
            val busy = state == Loaded.Busy || (retypedShown && typedState == Loaded.Busy)
            val words = typed?.words.takeIf { retypedShown }.orEmpty()
            val bitmap = typed?.bitmap?.takeIf { retypedShown } ?: shown?.bitmap
            Picture(page.id, busy, bitmap, words, marked) { update { current -> current.toggleKept(it.box) } }
        }
        Column(
            Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            shown?.let { ResultNotes(it, page.hasRoomForShot) }
            SwitchRow(R.string.correct_colours, page.correction) { value -> update { it.copy(correction = value) } }
            SwitchRow(R.string.reduce_glare, page.reduceGlare) { value -> update { it.copy(reduceGlare = value) } }
            SwitchRow(R.string.retype_text, on) { value -> update { it.retype(value, format) } }
            if (!on && page.rebuild != null) Note(stringResource(R.string.retype_outdated))
            if (on) {
                RetypeControls(
                    typedState,
                    original,
                    { original = it },
                    marked,
                    { marked = it },
                ) { word -> update { it.toggleKept(word.box) } }
            }
        }
    }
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
    state: Loaded<RetypedImage>,
    original: Boolean,
    onOriginal: (Boolean) -> Unit,
    marked: Boolean,
    onMarked: (Boolean) -> Unit,
    onToggle: (PreviewWord) -> Unit,
) {
    var listing by rememberSaveable { mutableStateOf(false) }
    when (val image = (state as? Loaded.Done)?.value) {
        is RetypedImage.Fallen -> {
            Note(stringResource(fallbackText(image.reason)))
        }

        is RetypedImage.Typed -> {
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp)) {
                listOf(false, true).forEachIndexed { index, value ->
                    SegmentedButton(
                        selected = original == value,
                        onClick = { onOriginal(value) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                    ) { Text(stringResource(if (value) R.string.retype_original else R.string.retype_retyped)) }
                }
            }
            SwitchRow(R.string.retype_mark, marked, onMarked)
            Note(stringResource(R.string.retype_counts, image.retyped, image.pictured))
            TextButton(onClick = { listing = true }) { Text(stringResource(R.string.retype_words)) }
            if (listing) WordList(image.words, onToggle) { listing = false }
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
