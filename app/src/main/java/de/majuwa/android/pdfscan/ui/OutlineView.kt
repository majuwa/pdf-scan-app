package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.Quad
import kotlin.math.roundToInt

private const val DEGREES_PER_TURN = 90f
private const val MAGNIFICATION = 3f
private val TOUCH_RADIUS = 24.dp
private val HANDLE_RADIUS = 12.dp
private val MARGIN = 28.dp
private val MAGNIFIER_SIZE = DpSize(128.dp, 128.dp)
private val MAGNIFIER_DISTANCE = 104.dp

/** The photo with the four corners of the page. [onOutline] is called when a drag ends. */
@Composable
fun OutlineView(
    images: PageImages,
    page: Page,
    modifier: Modifier,
    onOutline: (Quad) -> Unit,
) {
    val state by loaded(page.photo) { images.photo(page.photo) }
    Box(modifier, contentAlignment = Alignment.Center) {
        when (val photo = state) {
            Loaded.Busy -> {
                CircularProgressIndicator(Modifier.size(48.dp))
            }

            Loaded.Failed -> {
                Text(
                    stringResource(R.string.photo_error),
                    modifier = Modifier.padding(32.dp),
                    textAlign = TextAlign.Center,
                )
            }

            is Loaded.Done -> {
                OutlineEditor(photo.value, page, Modifier.matchParentSize(), onOutline)
            }
        }
    }
}

@Composable
private fun OutlineEditor(
    photo: ImageBitmap,
    page: Page,
    modifier: Modifier,
    onOutline: (Quad) -> Unit,
) {
    // One state per page: the gesture handler below lives longer than one stored outline.
    var outline by remember(page.photo) { mutableStateOf(page.outline) }
    LaunchedEffect(page.photo, page.outline) { outline = page.outline }
    var dragged by remember { mutableStateOf<Int?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val latestOutline by rememberUpdatedState(onOutline)
    val turns = page.quarterTurns
    val colour = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.outline_description)

    fun frame(
        size: IntSize,
        inset: Float,
    ) = PhotoFrame(photo.width, photo.height, size.width, size.height, inset, turns)

    Canvas(
        modifier
            .semantics { contentDescription = description }
            .systemGestureExclusion()
            .magnifier(
                sourceCenter = {
                    val index = dragged
                    if (index == null) {
                        Offset.Unspecified
                    } else {
                        val corner = frame(viewSize, MARGIN.toPx()).toScreen(outline.corners[index])
                        Offset(corner.x, corner.y)
                    }
                },
                magnifierCenter = {
                    val index = dragged
                    if (index == null) {
                        Offset.Unspecified
                    } else {
                        // Above the finger, or below it near the top.
                        val corner = frame(viewSize, MARGIN.toPx()).toScreen(outline.corners[index])
                        val distance = MAGNIFIER_DISTANCE.toPx()
                        val y = if (corner.y > distance) corner.y - distance else corner.y + distance
                        Offset(corner.x, y)
                    }
                },
                zoom = MAGNIFICATION,
                size = MAGNIFIER_SIZE,
                cornerRadius = MAGNIFIER_SIZE.width / 2,
                elevation = 4.dp,
            ).pointerInput(photo, page.photo, turns) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    viewSize = size
                    val frame = frame(size, MARGIN.toPx())
                    val index =
                        frame.cornerAt(outline, down.position.x, down.position.y, TOUCH_RADIUS.toPx())
                            ?: return@awaitEachGesture
                    // The corner keeps its distance to the finger, so it does not jump when touched.
                    val corner = frame.toScreen(outline.corners[index])
                    val grab = Offset(corner.x, corner.y) - down.position
                    down.consume()
                    dragged = index
                    drag(down.id) { change ->
                        if (change.positionChange() != Offset.Zero) {
                            val target = change.position + grab
                            outline = outline.withCorner(index, frame.toPhoto(target.x, target.y))
                        }
                        change.consume()
                    }
                    dragged = null
                    latestOutline(outline)
                }
            },
    ) {
        val frame = frame(IntSize(size.width.roundToInt(), size.height.roundToInt()), MARGIN.toPx())
        drawPhoto(photo, frame, turns)
        drawOutline(frame, outline, colour)
    }
}

private fun DrawScope.drawPhoto(
    photo: ImageBitmap,
    frame: PhotoFrame,
    turns: Int,
) {
    val sideways = turns % 2 != 0
    val width = if (sideways) frame.height else frame.width
    val height = if (sideways) frame.width else frame.height
    val centre = Offset(frame.left + frame.width / 2, frame.top + frame.height / 2)
    rotate(turns * DEGREES_PER_TURN, centre) {
        drawImage(
            photo,
            dstOffset = IntOffset((centre.x - width / 2).roundToInt(), (centre.y - height / 2).roundToInt()),
            dstSize = IntSize(width.roundToInt(), height.roundToInt()),
        )
    }
}

private fun DrawScope.drawOutline(
    frame: PhotoFrame,
    outline: Quad,
    colour: Color,
) {
    val corners = outline.corners.map { frame.toScreen(it) }.map { Offset(it.x, it.y) }
    val path =
        Path().apply {
            moveTo(corners[0].x, corners[0].y)
            corners.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
    // A white line under the coloured one stays visible on dark and light photos.
    drawPath(path, Color.White, style = Stroke(4.dp.toPx()))
    drawPath(path, colour, style = Stroke(2.dp.toPx()))
    // Rings with a small centre leave the page corner visible.
    corners.forEach {
        drawCircle(Color.White, HANDLE_RADIUS.toPx(), it, style = Stroke(4.dp.toPx()))
        drawCircle(colour, HANDLE_RADIUS.toPx(), it, style = Stroke(2.dp.toPx()))
        drawCircle(colour, 2.dp.toPx(), it)
    }
}
