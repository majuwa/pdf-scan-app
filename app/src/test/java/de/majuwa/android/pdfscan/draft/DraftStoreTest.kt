package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DraftStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "draft") }
    private val json by lazy { File(folder, "draft.json") }

    private fun loadedStore() = DraftStore(folder).also { it.load() }

    private fun photo(name: String) = File(folder.apply { mkdirs() }, name).apply { writeText(name) }

    private fun files() = folder.list().orEmpty().sorted()

    private val outline = Quad(Point(0.1, 0.2), Point(0.9, 0.1), Point(0.8, 0.9), Point(0.2, 0.8))

    @Test
    fun savesAndLoadsEverySetting() {
        listOf(PageFormat.A4, PageFormat.A5, PageFormat.Letter, PageFormat.Custom(120.0, 200.0)).forEach { format ->
            val draft =
                Draft(
                    pages = listOf(Page("a", outline, quarterTurns = 3, correction = false), Page("b")),
                    format = format,
                    pendingCapture = "c",
                )
            loadedStore().save(draft)

            assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
        }
        assertTrue(json.readText().contains("\"version\":1"))
        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun removesUnusedFilesAndKeepsThePendingCapture() {
        listOf("page", "pending", "unused", "draft.json.tmp").forEach(::photo)
        loadedStore().save(Draft(pages = listOf(Page("page")), pendingCapture = "pending"))
        photo("draft.json.tmp")

        DraftStore(folder).load()

        assertEquals(listOf("draft.json", "page", "pending"), files())
    }

    @Test
    fun brokenJsonIsLeftUntouched() = assertKept("{\"version\":1,\"pages\":[")

    @Test
    fun unknownVersionIsLeftUntouched() = assertKept("{\"version\":2,\"pages\":[],\"added\":true}")

    @Test
    fun missingVersionIsLeftUntouched() = assertKept("{\"pages\":[]}")

    @Test
    fun invalidValuesAreLeftUntouched() {
        assertKept("{\"version\":1,\"format\":{\"type\":\"custom\",\"widthMm\":1.0,\"heightMm\":100.0}}")
        assertKept("{\"version\":1,\"pages\":[{\"photo\":\"../outside\"}]}")
        val line = "{\"x\":0.5,\"y\":0.5}"
        val collapsed = "{\"topLeft\":$line,\"topRight\":$line,\"bottomRight\":$line,\"bottomLeft\":$line}"
        assertKept("{\"version\":1,\"pages\":[{\"photo\":\"a\",\"outline\":$collapsed}]}")
    }

    private fun assertKept(stored: String) {
        photo("a")
        photo("b")
        json.writeText(stored)

        repeat(2) {
            val store = DraftStore(folder)
            assertEquals(LoadResult.Unreadable, store.load())
            assertThrows(IllegalStateException::class.java) { store.save(Draft()) }
        }

        assertEquals(stored, json.readText())
        assertEquals(listOf("a", "b", "draft.json"), files())
    }

    @Test
    fun savingBeforeLoadingIsRefused() {
        assertThrows(IllegalStateException::class.java) { DraftStore(folder).save(Draft()) }
        assertFalse(json.exists())
    }

    @Test
    fun aMissingFileDeletesNothing() {
        photo("a")

        assertEquals(LoadResult.NoFile, DraftStore(folder).load())
        assertEquals(listOf("a"), files())
    }

    @Test
    fun newScanRemovesAllPhotos() {
        photo("a")
        photo("b")
        val store = loadedStore()
        store.save(Draft(pages = listOf(Page("a")), pendingCapture = "b"))

        assertEquals(Draft(), store.newScan())
        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun newScanReplacesAnUnreadableScan() {
        photo("a")
        json.writeText("broken")
        val store = loadedStore()

        store.newScan()
        store.save(Draft(format = PageFormat.A5))

        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun anInterruptedNewScanLeavesAReadableDraft() {
        photo("a")
        loadedStore().save(Draft(pages = listOf(Page("a"))))
        val interrupted = DraftStore(folder) { throw IOException("stopped") }
        interrupted.load()

        assertThrows(IOException::class.java) { interrupted.newScan() }

        assertEquals(listOf("a", "draft.json"), files())
        assertEquals(LoadResult.Loaded(Draft()), DraftStore(folder).load())
        assertEquals(listOf("draft.json"), files())
    }

    @Test
    fun `a photo is on the disk before the scan can refer to it`() {
        val folder = File(temporary.root, "synced")
        val synced = mutableListOf<Long>()
        val store = DraftStore(folder, sync = { synced += it.channel.size() })
        store.load()

        store.writePhoto("p.jpg", "photo".byteInputStream())

        assertEquals(listOf(5L), synced)
        assertFalse(File(folder, "draft.json").exists())
    }
}
