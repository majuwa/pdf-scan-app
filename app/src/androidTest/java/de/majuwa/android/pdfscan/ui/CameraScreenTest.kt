package de.majuwa.android.pdfscan.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The two refused states are shown directly: a permission cannot be taken back during a test. */
@RunWith(AndroidJUnit4::class)
class CameraScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val asked = mutableListOf<String>()

    private fun show(access: CameraAccess) {
        compose.setContent {
            MaterialTheme {
                CameraAccessNeeded(
                    access = access,
                    onAllow = { asked += "allow" },
                    onSettings = { asked += "settings" },
                    onCameraApp = { asked += "camera app" },
                    onAddPhotos = { asked += "photos" },
                )
            }
        }
    }

    private fun node(text: Int) = compose.onNodeWithText(context.getString(text))

    private fun click(vararg texts: Int) {
        texts.forEach { node(it).performClick() }
        compose.waitForIdle()
    }

    @Test
    fun refusedOnceCanBeAskedAgain() {
        show(CameraAccess.DENIED)

        node(R.string.camera_needed).assertIsDisplayed()
        node(R.string.camera_open_app_note).assertIsDisplayed()
        node(R.string.camera_settings).assertDoesNotExist()
        click(R.string.camera_allow, R.string.camera_open_app, R.string.add_photos)

        assertEquals(listOf("allow", "camera app", "photos"), asked)
    }

    @Test
    fun refusedForGoodLeadsToTheSettings() {
        show(CameraAccess.BLOCKED)

        node(R.string.camera_allow).assertDoesNotExist()
        click(R.string.camera_settings, R.string.camera_open_app, R.string.add_photos)

        assertEquals(listOf("settings", "camera app", "photos"), asked)
    }

    @Test
    fun theManifestAsksForTheCamera() {
        val requested =
            context.packageManager
                .getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                ).requestedPermissions
                .orEmpty()
                .filter { it.startsWith("android.permission.") }

        assertEquals(setOf(Manifest.permission.CAMERA, Manifest.permission.INTERNET), requested.toSet())
    }
}
