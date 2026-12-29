package de.majuwa.android.pdfscan

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import de.majuwa.android.pdfscan.draft.MAX_SHOTS
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.ui.Message
import de.majuwa.android.pdfscan.ui.PdfScanTheme
import de.majuwa.android.pdfscan.ui.ScanActions
import de.majuwa.android.pdfscan.ui.ScanApp
import de.majuwa.android.pdfscan.ui.ScanViewModel
import de.majuwa.android.pdfscan.ui.Screen
import de.majuwa.android.pdfscan.ui.exportFileName
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val viewModel: ScanViewModel by viewModels()

    // Registered with the activity, so that a result still arrives after the app was stopped.
    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { viewModel.captureFinished(it) }
    private val pickPhotos =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { viewModel.importPhotos(it) }

    // A page has room for two further shots.
    private val pickShots =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_SHOTS - 1)) {
            viewModel.importShots(it)
        }
    private val requestCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            viewModel.camera.answered(it, shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
        }
    private val createPdf =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
            it?.let(viewModel::export)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions =
            ScanActions(
                openCamera = ::openCamera,
                takeWithCameraApp = ::takeWithCameraApp,
                openCameraApp = ::openCameraApp,
                openAppSettings = ::openAppSettings,
                addPhotos = ::addPhotos,
                addShotPhotos = ::addShotPhotos,
                exportPdf = { exportPdf(withText = true) },
                exportPdfWithoutText = { exportPdf(withText = false) },
                shareReport = ::shareReport,
            )
        setContent {
            PdfScanTheme {
                ScanApp(viewModel, actions)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The permission may have changed in the settings.
        viewModel.camera.checked(cameraGranted())
        // Another activity may have changed the scans.
        if (viewModel.screen.value == Screen.Library) viewModel.library.refresh()
    }

    private fun cameraGranted(): Boolean =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Shows the camera screen, and asks for the permission when it is missing. */
    private fun openCamera(shotOf: String?) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            viewModel.report(Message.NoCamera)
            return
        }
        viewModel.show(Screen.Camera(shotOf))
        val granted = cameraGranted()
        viewModel.camera.checked(granted)
        if (!granted) requestCamera.launch(Manifest.permission.CAMERA)
    }

    /** The camera app returns its photo to the app. Only possible with the permission. */
    private fun takeWithCameraApp(shotOf: String?) {
        lifecycleScope.launch {
            viewModel.takePhoto(shotOf) {
                takePicture.launch(FileProvider.getUriForFile(this@MainActivity, "$packageName.photos", it))
            }
        }
    }

    /** Only opens the camera app; without the permission Android refuses to let it return a photo. */
    private fun openCameraApp() {
        try {
            startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoCamera)
        } catch (ignored: SecurityException) {
            viewModel.report(Message.NoCamera)
        }
    }

    private fun openAppSettings() {
        val details = Uri.fromParts("package", packageName, null)
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, details))
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoPicker)
        }
    }

    private fun addPhotos() {
        viewModel.prepareImport(null)
        pick(pickPhotos::launch)
    }

    private fun addShotPhotos(page: String) {
        viewModel.prepareImport(page)
        pick(pickShots::launch)
    }

    private fun pick(launch: (PickVisualMediaRequest) -> Unit) {
        val request =
            PickVisualMediaRequest
                .Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                .setOrderedSelection(true)
                .build()
        try {
            launch(request)
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoPicker)
        }
    }

    private fun shareReport(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            startActivity(Intent.createChooser(send, null))
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoPicker)
        }
    }

    private fun exportPdf(withText: Boolean) {
        viewModel.prepareExport(withText)
        val name = (viewModel.scan.value as? ScanState.Ready)?.draft?.name
        try {
            createPdf.launch(exportFileName(name) ?: getString(R.string.export_file_name, LocalDate.now().toString()))
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoPicker)
        }
    }
}
