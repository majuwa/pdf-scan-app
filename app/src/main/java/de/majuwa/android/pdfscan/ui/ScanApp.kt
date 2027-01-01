package de.majuwa.android.pdfscan.ui

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.ScanState

@Composable
fun ScanApp(
    viewModel: ScanViewModel,
    actions: ScanActions,
) {
    val scan by viewModel.scan.collectAsStateWithLifecycle()
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val export by viewModel.exporting.progress.collectAsStateWithLifecycle()
    val current by viewModel.library.current.collectAsStateWithLifecycle()
    val images = current?.let { viewModel.opened(it.id) }?.images
    val snackbar = remember { SnackbarHostState() }

    Surface(modifier = Modifier.fillMaxSize()) {
        val messages = @Composable { SnackbarHost(snackbar) }
        val draft = (scan as? ScanState.Ready)?.draft
        val editor = screen as? Screen.Editor
        val page = draft?.pages?.firstOrNull { it.id == editor?.page }
        // Kept while a page opened from the report is shown; new for each visit from the page list.
        val reportScroll =
            rememberSaveable(screen == Screen.Pages, saver = LazyListState.Saver) { LazyListState() }
        if (screen == Screen.Library) {
            // Without a scan to go back to, back leaves the app as from the first screen.
            val canReturn = current != null && scan != ScanState.Deleted
            BackHandler(canReturn) { viewModel.show(Screen.Pages) }
            LibraryScreen(viewModel, canReturn, messages)
        } else if (draft != null && editor != null && page != null) {
            val back = if (editor.fromReport) Screen.Report else Screen.Pages
            BackHandler { viewModel.show(back) }
            images?.let { EditorScreen(viewModel, it, actions, draft, page, editor, messages) }
        } else if (screen is Screen.Camera) {
            val shotOf = (screen as Screen.Camera).shotOf
            BackHandler { viewModel.show(leaveCamera(shotOf)) }
            CameraScreen(viewModel, actions, shotOf, messages)
        } else if (screen == Screen.Report) {
            BackHandler { viewModel.show(Screen.Pages) }
            ReportScreen(viewModel, actions, reportScroll, messages)
        } else {
            PageListScreen(viewModel, images, scan, actions, messages)
        }
    }
    export?.let { ExportDialog(it, viewModel.exporting::cancel) }
    val unreadPage by viewModel.exporting.unreadPage.collectAsStateWithLifecycle()
    unreadPage?.let {
        ConfirmDialog(
            title = stringResource(R.string.unread_title),
            text = stringResource(R.string.unread_text, it),
            confirm = stringResource(R.string.unread_confirm),
            onConfirm = actions.exportPdfWithoutText,
            onDismiss = viewModel.exporting::unreadPageShown,
        )
    }
    Messages(viewModel, snackbar)
}

/** Where the camera screen leads back to: to the page that was to get a shot. */
internal fun leaveCamera(shotOf: String?): Screen = shotOf?.let { Screen.Editor(it) } ?: Screen.Pages

@Composable
private fun Messages(
    viewModel: ScanViewModel,
    snackbar: SnackbarHostState,
) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it.text(resources))
            viewModel.messageShown()
        }
    }
}

private fun Message.text(resources: Resources): String =
    when (this) {
        Message.PhotoUnreadable -> resources.getString(R.string.message_photo_unreadable)
        Message.NoCamera -> resources.getString(R.string.message_no_camera)
        Message.CaptureFailed -> resources.getString(R.string.message_capture_failed)
        Message.NoPicker -> resources.getString(R.string.message_no_picker)
        Message.SaveFailed -> resources.getString(R.string.message_save_failed)
        Message.Exported -> resources.getString(R.string.message_exported)
        Message.ExportFailed -> resources.getString(R.string.message_export_failed)
        Message.ExportCancelled -> resources.getString(R.string.message_export_cancelled)
        Message.ScanDeleted -> resources.getString(R.string.message_scan_deleted)
        is Message.ImportFailed -> resources.getQuantityString(R.plurals.message_import_failed, count, count)
    }

@Composable
private fun ExportDialog(
    progress: ExportProgress,
    onCancel: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    AlertDialog(
        // Only the button ends an export, not a tap beside the dialog or back.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress.count > 0) {
                    Text(stringResource(R.string.export_page, progress.page, progress.count))
                }
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
