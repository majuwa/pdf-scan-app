package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.removeShot
import de.majuwa.android.pdfscan.draft.withOutline
import de.majuwa.android.pdfscan.imaging.CorrectionModel
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.straightened

private const val QUARTERS = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: ScanViewModel,
    images: PageImages,
    actions: ScanActions,
    draft: Draft,
    page: Page,
    editor: Screen.Editor,
    messages: @Composable () -> Unit,
) {
    val view = editor.view
    val number = draft.pages.indexOfFirst { it.id == page.id } + 1
    val update = { change: (Page) -> Page -> viewModel.change { edit { it.update(page.id, change) } } }
    var chosen by rememberSaveable(page.id) { mutableIntStateOf(0) }
    val shot = chosen.coerceIn(0, page.shots.size)

    Scaffold(
        snackbarHost = messages,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.page_number, number)) },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.show(if (editor.fromReport) Screen.Report else Screen.Pages) },
                    ) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(
                        onClick = { update { it.copy(quarterTurns = (it.quarterTurns + 1).mod(QUARTERS)) } },
                    ) {
                        Icon(painterResource(R.drawable.ic_rotate), contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.turn_page))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ViewChoice(view) { viewModel.show(editor.copy(view = it)) }
            when (view) {
                EditorView.OUTLINE -> {
                    val shown = page.shown(shot)
                    val file = page.shots.getOrNull(shot - 1)?.photo
                    // A view of its own for each shot, so that no old photo shows under a new outline.
                    key(shown.photo) {
                        OutlineView(images, shown, Modifier.weight(1f).fillMaxWidth()) { outline ->
                            update { it.withOutline(file, outline) }
                        }
                    }
                    OutlineActions(
                        page = shown,
                        canSplit = shot == 0,
                        onStraighten = { update { it.withOutline(file, shown.outline.straightened()) } },
                        onSplit = { viewModel.change { split(page) } },
                    )
                    ShotRow(
                        page = page,
                        selected = shot,
                        onSelect = { chosen = it },
                        onCamera = { actions.openCamera(page.id) },
                        onPhotos = { actions.addShotPhotos(page.id) },
                        onRemove = { photo ->
                            chosen = 0
                            viewModel.change { removeShot(page.id, photo) }
                        },
                    )
                }

                EditorView.RESULT -> {
                    ResultView(images, page, draft.format, Modifier.weight(1f), update)
                }
            }
        }
    }
}

@Composable
private fun ViewChoice(
    selected: EditorView,
    onSelect: (EditorView) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp)) {
        EditorView.entries.forEach { view ->
            SegmentedButton(
                selected = view == selected,
                onClick = { onSelect(view) },
                shape = SegmentedButtonDefaults.itemShape(view.ordinal, EditorView.entries.size),
            ) {
                val label = if (view == EditorView.OUTLINE) R.string.view_outline else R.string.view_result
                Text(stringResource(label))
            }
        }
    }
}

/** What can be done with the outline besides dragging it. */
@Composable
private fun OutlineActions(
    page: Page,
    canSplit: Boolean,
    onStraighten: () -> Unit,
    onSplit: () -> Unit,
) {
    val splittable =
        remember(page.outline, page.quarterTurns) { page.copy(shots = emptyList()).halves(page.id) != null }
    FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center) {
        TextButton(onClick = onStraighten, enabled = page.outline.curved) {
            Text(stringResource(R.string.straighten_edges))
        }
        if (canSplit) {
            TextButton(onClick = onSplit, enabled = splittable) { Text(stringResource(R.string.split_page)) }
        }
    }
}

/** The finished page as the PDF will show it, with what the correction did. */
@Composable
private fun ResultView(
    images: PageImages,
    page: Page,
    format: PageFormat,
    modifier: Modifier,
    update: ((Page) -> Page) -> Unit,
) {
    val state by loaded(page to format) { images.preview(page, format) }
    val shown = state
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            when (shown) {
                Loaded.Busy -> {
                    CircularProgressIndicator(Modifier.size(48.dp))
                }

                Loaded.Failed -> {
                    Text(stringResource(R.string.photo_error), textAlign = TextAlign.Center)
                }

                is Loaded.Done -> {
                    Image(
                        shown.value.bitmap,
                        contentDescription = stringResource(R.string.result_description),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (shown is Loaded.Done) {
            val lines =
                listOf(stringResource(correctionText(shown.value.correction))) +
                    mergeLines(shown.value.merge, shown.value.glareLeft, page.hasRoomForShot).map { it.text() }
            lines.forEach {
                Text(it, modifier = Modifier.padding(horizontal = 16.dp), textAlign = TextAlign.Center)
            }
        }
        SwitchRow(R.string.correct_colours, page.correction) { on -> update { it.copy(correction = on) } }
        SwitchRow(R.string.reduce_glare, page.reduceGlare) { on -> update { it.copy(reduceGlare = on) } }
    }
}

@Composable
private fun SwitchRow(
    label: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .heightIn(min = 56.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(label))
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun correctionText(model: CorrectionModel?): Int =
    when (model) {
        CorrectionModel.CURVED, CorrectionModel.PLANE -> R.string.correction_uneven
        CorrectionModel.UNIFORM -> R.string.correction_uniform
        CorrectionModel.NONE -> R.string.correction_none
        null -> R.string.correction_off
    }
