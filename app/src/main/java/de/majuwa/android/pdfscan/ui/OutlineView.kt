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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.bendingBy
import de.majuwa.android.pdfscan.imaging.edgeMiddle
import de.majuwa.android.pdfscan.imaging.edgePath
import kotlin.math.roundToInt

private const val DEGREES_PER_TURN = 90f
private const val MAGNIFICATION = 3f
private const val CURVE_STEPS = 48

/** One step of a screen reader action, in edge lengths. */
private const val BEND_STEP = 0.01
private val TOUCH_RADIUS = 24.dp
private val HANDLE_RADIUS = 12.dp
private val MIDDLE_RADIUS = 8.dp
private val MARGIN = 28.dp
private val MAGNIFIER_SIZE = DpSize(128.dp, 128.dp)
private val MAGNIFIER_DISTANCE = 104.dp

/**
 * The photo with the outline of the page: its corners and the handles that curve its edges.
 * [onOutline] is called when a drag changed it.
 */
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
    var outline by remember(page.id) { mutableStateOf(page.outline) }
    var dragged by remember { mutableStateOf<Handle?>(null) }
    // A suggested outline can arrive during a drag, which then goes on with what it started with.
    LaunchedEffect(page.id, page.outline) { if (dragged == null) outline = page.outline }
    val stored by rememberUpdatedState(page.outline)
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val latestOutline by rememberUpdatedState(onOutline)
    val turns = page.quarterTurns
    val colour = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.outline_description)
    val actions = bendActions(page) { latestOutline(it) }

    fun frame(
        size: IntSize,
        inset: Float,
    ) = PhotoFrame(photo.width, photo.height, size.width, size.height, inset, turns)

    Canvas(
        modifier
            .semantics {
                contentDescription = description
                customActions = actions
            }.systemGestureExclusion()
            .magnifier(
                sourceCenter = {
                    val handle = dragged
                    if (handle == null) {
                        Offset.Unspecified
                    } else {
                        val point = frame(viewSize, MARGIN.toPx()).toScreen(handle.on(outline))
                        Offset(point.x, point.y)
                    }
                },
                magnifierCenter = {
                    val handle = dragged
                    if (handle == null) {
                        Offset.Unspecified
                    } else {
                        // Above the finger, or below it near the top.
                        val point = frame(viewSize, MARGIN.toPx()).toScreen(handle.on(outline))
                        val distance = MAGNIFIER_DISTANCE.toPx()
                        val y = if (point.y > distance) point.y - distance else point.y + distance
                        Offset(point.x, y)
                    }
                },
                zoom = MAGNIFICATION,
                size = MAGNIFIER_SIZE,
                cornerRadius = MAGNIFIER_SIZE.width / 2,
                elevation = 4.dp,
            ).pointerInput(photo, page.id, turns) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    viewSize = size
                    val frame = frame(size, MARGIN.toPx())
                    val handle =
                        frame.handleAt(
                            outline,
                            outline.bendableEdges(turns),
                            down.position.x,
                            down.position.y,
                            TOUCH_RADIUS.toPx(),
                        ) ?: return@awaitEachGesture
                    // The handle keeps its distance to the finger, so it does not jump when touched.
                    val point = frame.toScreen(handle.on(outline))
                    val grab = Offset(point.x, point.y) - down.position
                    down.consume()
                    dragged = handle
                    val before = outline
                    drag(down.id) { change ->
                        if (change.positionChange() != Offset.Zero) {
                            val target = change.position + grab
                            // A curve is bent from how it was, so that dragging back restores it.
                            val base = if (handle is Handle.Middle) before else outline
                            val next = base.moved(handle, frame.toPhoto(target.x, target.y))
                            if (next != base) outline = next
                        }
                        change.consume()
                    }
                    dragged = null
                    if (outline != before) latestOutline(outline) else outline = stored
                }
            },
    ) {
        val frame = frame(IntSize(size.width.roundToInt(), size.height.roundToInt()), MARGIN.toPx())
        drawPhoto(photo, frame, turns)
        drawOutline(frame, outline, outline.bendableEdges(turns), colour)
    }
}

/** For screen readers, which cannot drag: bends the top and bottom edge of the shown page in steps. */
@Composable
private fun bendActions(
    page: Page,
    onOutline: (Quad) -> Unit,
): List<CustomAccessibilityAction> =
    listOf(
        Triple(R.string.bend_top_out, 0, -BEND_STEP),
        Triple(R.string.bend_top_in, 0, BEND_STEP),
        Triple(R.string.bend_bottom_out, 2, -BEND_STEP),
        Triple(R.string.bend_bottom_in, 2, BEND_STEP),
    ).map { (label, shownEdge, amount) ->
        CustomAccessibilityAction(stringResource(label)) {
            val edge = (shownEdge - page.quarterTurns).mod(Quad.SIDES)
            val bent = page.outline.bendingBy(edge, amount)
            val usable = bent.isValid()
            if (usable) onOutline(bent)
            usable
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
    bendable: List<Int>,
    colour: Color,
) {
    fun screen(point: Point) = frame.toScreen(point).let { Offset(it.x, it.y) }
    val path =
        Path().apply {
            val start = screen(outline.topLeft)
            moveTo(start.x, start.y)
            repeat(Quad.SIDES) { side ->
                val steps = if (outline.bends[side].isEmpty()) 1 else CURVE_STEPS
                outline
                    .edgePath(side, steps)
                    .drop(1)
                    .map(::screen)
                    .forEach { lineTo(it.x, it.y) }
            }
            close()
        }
    // A white line under the coloured one stays visible on dark and light photos.
    drawPath(path, Color.White, style = Stroke(4.dp.toPx()))
    drawPath(path, colour, style = Stroke(2.dp.toPx()))

    // Rings with a small centre leave the page border visible.
    fun handle(
        centre: Offset,
        radius: Float,
    ) {
        drawCircle(Color.White, radius, centre, style = Stroke(4.dp.toPx()))
        drawCircle(colour, radius, centre, style = Stroke(2.dp.toPx()))
        drawCircle(colour, 2.dp.toPx(), centre)
    }
    outline.corners.forEach { handle(screen(it), HANDLE_RADIUS.toPx()) }
    bendable.forEach { handle(screen(outline.edgeMiddle(it)), MIDDLE_RADIUS.toPx()) }
}
