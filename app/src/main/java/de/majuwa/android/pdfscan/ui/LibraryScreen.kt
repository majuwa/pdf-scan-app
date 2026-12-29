package de.majuwa.android.pdfscan.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.ScanSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val LIST_WIDTH = 640.dp

/** All scans. [canReturn] is false when there is no open scan to go back to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: ScanViewModel,
    canReturn: Boolean,
    messages: @Composable () -> Unit,
) {
    val scans by viewModel.library.scans.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        snackbarHost = messages,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library)) },
                navigationIcon = {
                    if (canReturn) {
                        IconButton(onClick = { viewModel.show(Screen.Pages) }) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                Button(
                    onClick = viewModel.library::newScan,
                    modifier = Modifier.widthIn(max = LIST_WIDTH).fillMaxWidth().padding(16.dp),
                ) { Text(stringResource(R.string.new_scan)) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = LIST_WIDTH).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(scans, key = { it.id }) { scan ->
                    ScanRow(viewModel, scan, onRename = { renaming = scan.id }, onDelete = { deleting = scan.id })
                }
            }
        }
    }
    scans.firstOrNull { it.id == renaming }?.let { scan ->
        RenameDialog(
            current = scan.name.orEmpty(),
            onApply = { viewModel.library.rename(scan.id, it) },
            onDismiss = { renaming = null },
        )
    }
    scans.firstOrNull { it.id == deleting }?.let { scan ->
        ConfirmDialog(
            title = stringResource(R.string.scan_delete_title, title(scan)),
            text =
                if (scan.readable) {
                    pluralStringResource(R.plurals.scan_delete_text, scan.pages, scan.pages)
                } else {
                    stringResource(R.string.scan_delete_unreadable)
                },
            confirm = stringResource(R.string.delete_confirm),
            onConfirm = { viewModel.library.delete(scan.id) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun ScanRow(
    viewModel: ScanViewModel,
    scan: ScanSummary,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = title(scan)
    val openLabel = stringResource(R.string.scan_open, title)
    val images = viewModel.opened(scan.id)?.images
    Card(
        onClick = { viewModel.library.open(scan.id) },
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = openLabel, action = null) },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val first = scan.first
            if (first != null && images != null) {
                Thumbnail(images, first, scan.format, 1)
            } else {
                Box(Modifier.size(96.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (scan.readable) {
                    Text(pluralStringResource(R.plurals.scan_pages, scan.pages, scan.pages))
                } else {
                    Text(stringResource(R.string.scan_unreadable))
                }
                Text(
                    stringResource(R.string.scan_changed, date(scan.changed)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (scan.readable) {
                IconButton(onClick = onRename) {
                    Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.scan_rename, title))
                }
            }
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.scan_delete, title))
            }
        }
    }
}

/** The name of [scan], else the day it was made where that is known. */
@Composable
private fun title(scan: ScanSummary): String =
    scan.name ?: if (scan.created > 0) {
        stringResource(R.string.scan_dated, date(scan.created))
    } else {
        stringResource(R.string.scan_undated)
    }

@Composable
private fun date(millis: Long): String {
    val locale: Locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter
        .ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
}

@Composable
private fun RenameDialog(
    current: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.rename_field)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(name)
                onDismiss()
            }) { Text(stringResource(R.string.rename_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
