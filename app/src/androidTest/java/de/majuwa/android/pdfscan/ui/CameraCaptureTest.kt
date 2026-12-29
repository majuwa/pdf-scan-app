package de.majuwa.android.pdfscan.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.MainActivity
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.ScanState
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MS = 60_000L

/** Needs a device with a camera; most emulators of CI have none, and then it is skipped. */
@RunWith(AndroidJUnit4::class)
class CameraCaptureTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun aPhotoBecomesAPage() {
        assumeTrue("No camera", context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        lateinit var model: ScanViewModel
        compose.runOnUiThread { model = ViewModelProvider(compose.activity)[ScanViewModel::class.java] }

        fun pages() = (model.scan.value as? ScanState.Ready)?.draft?.pages
        compose.waitUntil(TIMEOUT_MS) { pages() != null }
        val before = checkNotNull(pages()).size
        val shutter = context.getString(R.string.camera_shutter)

        compose.onNodeWithText(context.getString(R.string.take_photo)).performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasContentDescription(shutter) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(shutter).performClick()
        compose.waitUntil(TIMEOUT_MS) { checkNotNull(pages()).size > before }

        val added = checkNotNull(pages()).last()
        compose.waitUntil(TIMEOUT_MS) { (model.screen.value as? Screen.Editor)?.page == added.id }
        model.change { delete(added.id) }
        compose.waitUntil(TIMEOUT_MS) { checkNotNull(pages()).size == before }
    }
}
