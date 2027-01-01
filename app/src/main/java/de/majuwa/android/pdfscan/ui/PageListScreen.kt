package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.imaging.PageFormat

private val CONTENT_WIDTH = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageListScreen(
    viewModel: ScanViewModel,
    images: PageImages?,
    scan: ScanState,
    actions: ScanActions,
    messages: @Composable () -> Unit,
) {
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val draft = (scan as? ScanState.Ready)?.draft
    var chooseFormat by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        snackbarHost = messages,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                navigationIcon = {
                    // The import shows its progress here, and its scan stays the open one.
                    IconButton(onClick = { viewModel.show(Screen.Library) }, enabled = !importing) {
                        Icon(painterResource(R.drawable.ic_library), stringResource(R.string.library))
                    }
                },
                actions = {
                    if (draft != null) {
                        TextButton(onClick = { chooseFormat = true }) {
                            Text(stringResource(R.string.format_button, formatName(draft.format)))
                        }
                        TextButton(
                            onClick = viewModel.library::newScan,
                            enabled = (draft.pages.isNotEmpty() || draft.name != null) && !importing,
                        ) { Text(stringResource(R.string.new_scan)) }
                    }
                },
            )
        },
        bottomBar = {
            if (draft != null) AddAndExport(draft, importing, actions) { viewModel.show(Screen.Report) }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            when (scan) {
                ScanState.Loading, ScanState.Deleted -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }

                ScanState.Unreadable -> {
                    UnreadableScan(viewModel.library::newScan) { viewModel.show(Screen.Library) }
                }

                is ScanState.Ready -> {
                    images?.let { Pages(viewModel, it, scan.draft) }
                }
            }
            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    if (chooseFormat && draft != null) {
        FormatDialog(
            current = draft.format,
            onApply = { format -> viewModel.change { edit { it.copy(format = format) } } },
            onDismiss = { chooseFormat = false },
        )
    }
}

@Composable
private fun AddAndExport(
    draft: Draft,
    importing: Boolean,
    actions: ScanActions,
    onReport: () -> Unit,
) {
    var checking by rememberSaveable { mutableStateOf(false) }
    val retyped = retypedPages(draft)
    if (checking) {
        ConfirmDialog(
            title = stringResource(R.string.retype_export_title),
            text = stringResource(R.string.retype_export_text, retyped.joinToString(", ")),
            confirm = stringResource(R.string.retype_export_confirm),
            onConfirm = actions.exportPdf,
            onDismiss = { checking = false },
        )
    }
    Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = CONTENT_WIDTH).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { actions.openCamera(null) },
                    enabled = !importing,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.take_photo), textAlign = TextAlign.Center)
                }
                FilledTonalButton(onClick = actions.addPhotos, enabled = !importing, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.add_photos), textAlign = TextAlign.Center)
                }
            }
            Button(
                onClick = { if (retyped.isEmpty()) actions.exportPdf() else checking = true },
                enabled = draft.pages.isNotEmpty() && !importing,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.export_pdf)) }
            TextButton(
                onClick = onReport,
                enabled = draft.pages.isNotEmpty() && !importing,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.review_report)) }
        }
    }
}

@Composable
private fun UnreadableScan(
    onNewScan: () -> Unit,
    onLibrary: () -> Unit,
) {
    Column(
        Modifier.widthIn(max = CONTENT_WIDTH).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.unreadable_scan), textAlign = TextAlign.Center)
        Button(onClick = onNewScan) { Text(stringResource(R.string.new_scan)) }
        TextButton(onClick = onLibrary) { Text(stringResource(R.string.library)) }
    }
}

@Composable
private fun Pages(
    viewModel: ScanViewModel,
    images: PageImages,
    draft: Draft,
) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    if (draft.pages.isEmpty()) {
        Text(
            stringResource(R.string.empty_scan),
            modifier = Modifier.widthIn(max = CONTENT_WIDTH).padding(32.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
    } else {
        LazyColumn(
            modifier = Modifier.widthIn(max = CONTENT_WIDTH).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(draft.pages, key = { _, page -> page.id }) { index, page ->
                PageRow(
                    viewModel = viewModel,
                    images = images,
                    page = page,
                    format = draft.format,
                    number = index + 1,
                    count = draft.pages.size,
                    onDelete = { deleting = page.id },
                )
            }
        }
    }
    val index = draft.pages.indexOfFirst { it.id == deleting }
    if (index >= 0) {
        val id = draft.pages[index].id
        ConfirmDialog(
            title = stringResource(R.string.delete_title, index + 1),
            text = stringResource(R.string.delete_text),
            confirm = stringResource(R.string.delete_confirm),
            onConfirm = { viewModel.change { delete(id) } },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun PageRow(
    viewModel: ScanViewModel,
    images: PageImages,
    page: Page,
    format: PageFormat,
    number: Int,
    count: Int,
    onDelete: () -> Unit,
) {
    val editLabel = stringResource(R.string.page_edit, number)
    Card(
        onClick = { viewModel.show(Screen.Editor(page.id)) },
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = editLabel, action = null) },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(images, page, format, number)
            Text(
                stringResource(R.string.page_number, number),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = { viewModel.change { edit { it.move(page.id, -1) } } }, enabled = number > 1) {
                Icon(painterResource(R.drawable.ic_up), stringResource(R.string.page_earlier, number))
            }
            IconButton(onClick = { viewModel.change { edit { it.move(page.id, 1) } } }, enabled = number < count) {
                Icon(painterResource(R.drawable.ic_down), stringResource(R.string.page_later, number))
            }
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.page_delete, number))
            }
        }
    }
}

@Composable
internal fun Thumbnail(
    images: PageImages,
    page: Page,
    format: PageFormat,
    number: Int,
) {
    val state by loaded(page to format, images.cachedThumbnail(page, format)) { images.thumbnail(page, format) }
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        when (val thumbnail = state) {
            Loaded.Busy -> {
                CircularProgressIndicator(Modifier.size(24.dp))
            }

            Loaded.Failed -> {
                Text(stringResource(R.string.page_unavailable), textAlign = TextAlign.Center)
            }

            is Loaded.Done -> {
                Image(
                    thumbnail.value.bitmap,
                    contentDescription = stringResource(R.string.page_thumbnail, number),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
