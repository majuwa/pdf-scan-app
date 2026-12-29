package de.majuwa.android.pdfscan

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import de.majuwa.android.pdfscan.ui.Message
import de.majuwa.android.pdfscan.ui.PdfScanTheme
import de.majuwa.android.pdfscan.ui.ScanActions
import de.majuwa.android.pdfscan.ui.ScanApp
import de.majuwa.android.pdfscan.ui.ScanViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val viewModel: ScanViewModel by viewModels()

    // Registered with the activity, so that a result still arrives after the app was stopped.
    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { viewModel.captureFinished(it) }
    private val pickPhotos =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { viewModel.importPhotos(it) }
    private val createPdf =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
            it?.let(viewModel::export)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions =
            ScanActions(
                takePhoto = ::takePhoto,
                addPhotos = ::addPhotos,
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

    private fun takePhoto() {
        lifecycleScope.launch {
            viewModel.takePhoto {
                takePicture.launch(FileProvider.getUriForFile(this@MainActivity, "$packageName.photos", it))
            }
        }
    }

    private fun addPhotos() {
        val request =
            PickVisualMediaRequest
                .Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                .setOrderedSelection(true)
                .build()
        try {
            pickPhotos.launch(request)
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
        try {
            createPdf.launch(getString(R.string.export_file_name, LocalDate.now().toString()))
        } catch (ignored: ActivityNotFoundException) {
            viewModel.report(Message.NoPicker)
        }
    }
}
