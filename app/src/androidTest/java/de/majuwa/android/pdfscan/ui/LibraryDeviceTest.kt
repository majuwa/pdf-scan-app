package de.majuwa.android.pdfscan.ui

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.draft.ScanLibrary
import de.majuwa.android.pdfscan.draft.ScanSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** The list of scans on the file system of the device, and the files that a camera app may write. */
@RunWith(AndroidJUnit4::class)
class LibraryDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theScanFromBeforeStaysWhileASecondOneIsMadeAndDeleted() {
        val root = File(context.cacheDir, "library-${UUID.randomUUID()}")
        val draft = File(root, "scan/draft.json")
        try {
            File(root, "scan").mkdirs()
            draft.writeText("""{"version":3,"pages":[{"photo":"photo-a"}]}""")
            File(root, "scan/photo-a").writeText("photo")
            val before = draft.readBytes()
            val library = ScanLibrary(root, newSession = { ScanSession(it, { true }) })

            runBlocking {
                assertEquals("scan", library.startId())
                library.session("scan")?.load()
                val second = library.create()
                library.opened(second)
                library.delete(second)

                assertEquals(listOf("scan"), library.list().map { it.id })
                assertEquals("scan", library.startId())
                assertFalse(File(root, "scans/$second").exists())
            }
            assertArrayEquals(before, draft.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun theCameraAppCanBeGivenAFileOfANewScanAndOfTheOldOne() {
        listOf("scans/scan-device-test/photo.jpg", "scan/photo.jpg").forEach { path ->
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", File(context.filesDir, path))

            assertEquals("photo.jpg", uri.lastPathSegment)
        }
    }
}
