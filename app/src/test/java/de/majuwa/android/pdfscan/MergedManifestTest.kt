package de.majuwa.android.pdfscan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the manifest after the libraries were merged into it; the build passes its path. */
class MergedManifestTest {
    private val manifest =
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(File(checkNotNull(System.getProperty("mergedManifest")) { "No merged manifest" }))

    private fun names(tag: String): List<String> {
        val elements = manifest.getElementsByTagName(tag)
        return List(elements.length) { (elements.item(it) as Element).getAttribute("android:name") }
    }

    private fun elements(tag: String): List<Element> {
        val elements = manifest.getElementsByTagName(tag)
        return List(elements.length) { elements.item(it) as Element }
    }

    private fun components() = listOf("service", "receiver", "provider", "activity").flatMap { elements(it) }

    @Test
    fun `the app asks for the internet and the camera and nothing else`() {
        val permissions = names("uses-permission").filter { it.startsWith("android.permission.") }

        assertEquals(setOf("android.permission.INTERNET", "android.permission.CAMERA"), permissions.toSet())
    }

    @Test
    fun `no camera is required to install the app`() {
        val features =
            elements("uses-feature")
                .filter { it.getAttribute("android:name").startsWith("android.hardware.camera") }
                .associate { it.getAttribute("android:name") to it.getAttribute("android:required") }

        assertEquals(
            mapOf("android.hardware.camera" to "false", "android.hardware.camera.autofocus" to "false"),
            features,
        )
    }

    @Test
    fun `the camera library brings one disabled service and nothing else`() {
        val brought = components().filter { "androidx.camera" in it.getAttribute("android:name") }

        assertEquals(
            listOf("androidx.camera.core.impl.MetadataHolderService" to "false"),
            brought.map { it.getAttribute("android:name") to it.getAttribute("android:enabled") },
        )
    }

    @Test
    fun `nothing of the usage reporting is left`() {
        val names = components().map { it.getAttribute("android:name") }

        assertEquals(emptyList<String>(), names.filter { "datatransport" in it })
        // Without a registered backend the reporting has nowhere to send to, although there is a network.
        assertEquals(emptyList<String>(), names("meta-data").filter { it.startsWith("backend:") })
    }

    @Test
    fun `recognition keeps its own components`() {
        assertTrue("com.google.mlkit.common.internal.MlKitInitProvider" in names("provider"))
    }
}
