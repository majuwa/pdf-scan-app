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

    @Test
    fun `the app asks for the internet and nothing else`() {
        val permissions = names("uses-permission")

        assertEquals(listOf("android.permission.INTERNET"), permissions.filter { it.startsWith("android.permission.") })
    }

    @Test
    fun `nothing of the usage reporting is left`() {
        val components = listOf("service", "receiver", "provider", "activity").flatMap { names(it) }

        assertEquals(emptyList<String>(), components.filter { "datatransport" in it })
        // Without a registered backend the reporting has nowhere to send to, although there is a network.
        assertEquals(emptyList<String>(), names("meta-data").filter { it.startsWith("backend:") })
    }

    @Test
    fun `recognition keeps its own components`() {
        assertTrue("com.google.mlkit.common.internal.MlKitInitProvider" in names("provider"))
    }
}
