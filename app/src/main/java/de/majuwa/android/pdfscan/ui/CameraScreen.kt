package de.majuwa.android.pdfscan.ui

import androidx.camera.compose.CameraXViewfinder
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.camera.CameraSession
import de.majuwa.android.pdfscan.camera.CameraUnavailableException
import de.majuwa.android.pdfscan.imaging.CaptureHint

private val SHUTTER_SIZE = 72.dp
private val SHUTTER_ICON_SIZE = 36.dp
private val TEXT_WIDTH = 480.dp

/** The camera of the app, or, without the permission for it, what can be done instead. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    viewModel: ScanViewModel,
    actions: ScanActions,
    shotOf: String?,
    messages: @Composable () -> Unit,
) {
    val access by viewModel.camera.access.collectAsStateWithLifecycle()
    Scaffold(
        snackbarHost = messages,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = { viewModel.show(leaveCamera(shotOf)) }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    if (access == CameraAccess.GRANTED) {
                        TextButton(onClick = { actions.takeWithCameraApp(shotOf) }) {
                            Text(stringResource(R.string.camera_app))
                        }
                    }
                },
            )
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding()
        if (access == CameraAccess.GRANTED) {
            Viewfinder(viewModel.camera, shotOf, modifier)
        } else {
            CameraAccessNeeded(
                access = access,
                onAllow = { actions.openCamera(shotOf) },
                onSettings = actions.openAppSettings,
                onCameraApp = actions.openCameraApp,
                onAddPhotos = {
                    // What is added is to be seen.
                    viewModel.show(leaveCamera(shotOf))
                    if (shotOf == null) actions.addPhotos() else actions.addShotPhotos(shotOf)
                },
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun Viewfinder(
    camera: CameraRun,
    shotOf: String?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val session = remember { CameraSession(context) }
    var unavailable by remember { mutableStateOf(false) }
    val surfaceRequest by session.surfaceRequest.collectAsStateWithLifecycle()
    val hint by session.hint.collectAsStateWithLifecycle()
    val problem by session.problem.collectAsStateWithLifecycle()
    val busy by camera.busy.collectAsStateWithLifecycle()

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(session, owner) {
        try {
            session.run(owner, view.display)
        } catch (ignored: CameraUnavailableException) {
            unavailable = true
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val request = surfaceRequest
            when {
                request != null -> {
                    CameraXViewfinder(
                        surfaceRequest = request,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        isTapToFocusEnabled = true,
                    )
                }

                !unavailable -> {
                    CircularProgressIndicator()
                }
            }
            CameraNotice(hint, unavailable || problem, Modifier.align(Alignment.TopCenter))
        }
        if (shotOf != null) {
            Text(
                stringResource(R.string.shot_camera_note),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                textAlign = TextAlign.Center,
            )
        }
        Shutter(enabled = surfaceRequest != null && !problem && !busy, busy = busy) {
            val rotation = view.display.rotation
            camera.shoot(shotOf) { session.shoot(it, rotation) }
        }
    }
}

/** The one thing to tell over the picture, announced by screen readers when it changes. */
@Composable
private fun CameraNotice(
    hint: CaptureHint?,
    unavailable: Boolean,
    modifier: Modifier,
) {
    val text =
        when {
            unavailable -> R.string.camera_unavailable
            hint == CaptureHint.BLUR -> R.string.hint_blur
            hint == CaptureHint.GLARE -> R.string.hint_glare
            hint == CaptureHint.TILT -> R.string.hint_tilt
            else -> null
        }
    // Stays in place without a text, so that a change in it is announced.
    Box(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (text != null) {
            Surface(
                modifier = Modifier.padding(16.dp).widthIn(max = TEXT_WIDTH),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp,
            ) {
                Row(
                    Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                    Text(stringResource(text))
                }
            }
        }
    }
}

@Composable
private fun Shutter(
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    Box(Modifier.padding(16.dp).size(SHUTTER_SIZE), contentAlignment = Alignment.Center) {
        FilledIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxSize()) {
            Icon(
                painterResource(R.drawable.ic_camera),
                stringResource(R.string.camera_shutter),
                Modifier.size(SHUTTER_ICON_SIZE),
            )
        }
        if (busy) CircularProgressIndicator(Modifier.fillMaxSize())
    }
}

/** Why there is no camera, and the other ways to a photo. */
@Composable
fun CameraAccessNeeded(
    access: CameraAccess,
    onAllow: () -> Unit,
    onSettings: () -> Unit,
    onCameraApp: () -> Unit,
    onAddPhotos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.camera_needed),
            modifier = Modifier.widthIn(max = TEXT_WIDTH),
            textAlign = TextAlign.Center,
        )
        if (access == CameraAccess.BLOCKED) {
            Button(onClick = onSettings) { Text(stringResource(R.string.camera_settings)) }
        } else {
            Button(onClick = onAllow) { Text(stringResource(R.string.camera_allow)) }
        }
        OutlinedButton(onClick = onCameraApp) { Text(stringResource(R.string.camera_open_app)) }
        Text(
            stringResource(R.string.camera_open_app_note),
            modifier = Modifier.widthIn(max = TEXT_WIDTH),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = onAddPhotos) { Text(stringResource(R.string.add_photos)) }
    }
}
