package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.imaging.Point
import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.imaging.bendingBy
import de.majuwa.android.pdfscan.text.Box
import de.majuwa.android.pdfscan.text.PageReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.random.Random

class DraftStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "draft").apply { mkdirs() } }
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
        assertTrue(json.readText().contains("\"version\":6"))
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
    fun `a draft of version 1 is loaded with everything and ids from the photo names`() {
        photo("a")
        photo("b")
        val corner = { x: Double, y: Double -> "{\"x\":$x,\"y\":$y}" }
        val stored =
            "{\"topLeft\":${corner(0.1, 0.2)},\"topRight\":${corner(0.9, 0.1)}," +
                "\"bottomRight\":${corner(0.8, 0.9)},\"bottomLeft\":${corner(0.2, 0.8)}}"
        json.writeText(
            "{\"version\":1,\"format\":{\"type\":\"a5\"},\"pendingCapture\":\"c\",\"pages\":[" +
                "{\"photo\":\"a\",\"outline\":$stored,\"quarterTurns\":3,\"correction\":false},{\"photo\":\"b\"}]}",
        )

        val loaded = DraftStore(folder).load()

        val expected =
            Draft(
                pages = listOf(Page("a", outline, quarterTurns = 3, correction = false, id = "a"), Page("b", id = "b")),
                format = PageFormat.A5,
                pendingCapture = "c",
            )
        assertEquals(LoadResult.Loaded(expected), loaded)
        assertEquals(listOf("a", "b", "draft.json"), files())
    }

    @Test
    fun `curved edges and shared photos are stored`() {
        photo("a")
        val curved = outline.bendingBy(0, -0.03)
        val draft = Draft(pages = listOf(Page("a", curved), Page("a", outline, id = "second")))
        loadedStore().save(draft)

        assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
        assertEquals(listOf("a", "draft.json"), files())
    }

    @Test
    fun `two pages with one id are left untouched`() {
        assertKept("{\"version\":2,\"pages\":[{\"photo\":\"a\"},{\"photo\":\"b\",\"id\":\"a\"}]}")
    }

    @Test
    fun `a page with an unusable outline gets the default one and the rest of the scan stays`() {
        photo("a")
        photo("b")
        val point = Point(0.5, 0.5)
        val collapsed = Quad(point, point, point, point)
        val crossing = Quad.DEFAULT.copy(topBend = listOf(Point(0.5, 0.99)), bottomBend = listOf(Point(0.5, 0.01)))
        for (bad in listOf(collapsed, crossing)) {
            loadedStore().save(Draft(pages = listOf(Page("a", bad, quarterTurns = 1), Page("b", outline))))

            val loaded = DraftStore(folder).load()

            val expected = listOf(Page("a", quarterTurns = 1), Page("b", outline))
            assertEquals(LoadResult.Loaded(Draft(pages = expected)), loaded)
            assertEquals(listOf("a", "b", "draft.json"), files())
        }
    }

    @Test
    fun `curved pages can be turned, split, stored and loaded`() {
        photo("a")
        val random = Random(7)

        fun jitter(
            x: Double,
            y: Double,
        ) = Point(x + random.nextDouble(-0.08, 0.08), y + random.nextDouble(-0.08, 0.08))
        var splits = 0
        repeat(150) {
            var quad = Quad(jitter(0.15, 0.15), jitter(0.85, 0.15), jitter(0.85, 0.85), jitter(0.15, 0.85))
            // Up to strong bends, so that many cases are close to what is just allowed.
            for (side in 0 until Quad.SIDES) {
                if (random.nextBoolean()) quad = quad.bendingBy(side, random.nextDouble(-0.2, 0.2))
            }
            if (!quad.isValid()) return@repeat
            for (turns in 0..3) {
                assertTrue("turned $turns: $quad", quad.turned(turns).isValid())
                val draft = Draft(pages = listOf(Page("a", quad, turns)))
                val split = draft.split("a", "new")
                if (split != draft) splits++
                loadedStore().save(split)

                assertEquals("turns $turns: $quad", LoadResult.Loaded(split), DraftStore(folder).load())
            }
        }
        assertTrue("only $splits splits", splits > 100)
    }

    @Test
    fun `shots are stored and clean-up keeps their files`() {
        listOf("a", "b", "c", "unused").forEach(::photo)
        val draft = Draft(pages = listOf(Page("a", shots = listOf(Shot("b", outline), Shot("c")))))
        loadedStore().save(draft)

        assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
        assertEquals(listOf("a", "b", "c", "draft.json"), files())
    }

    @Test
    fun `a draft of version 2 is loaded with every setting and keeps its photos`() {
        photo("a")
        val corner = { x: Double, y: Double -> "{\"x\":$x,\"y\":$y}" }
        val stored =
            "{\"topLeft\":${corner(0.1, 0.2)},\"topRight\":${corner(0.9, 0.1)}," +
                "\"bottomRight\":${corner(0.8, 0.9)},\"bottomLeft\":${corner(0.2, 0.8)}}"
        json.writeText(
            "{\"version\":2,\"format\":{\"type\":\"letter\"},\"pages\":[{\"photo\":\"a\",\"outline\":$stored," +
                "\"quarterTurns\":1,\"correction\":false,\"id\":\"p\",\"reduceGlare\":true}]}",
        )

        val loaded = DraftStore(folder).load()

        val page = Page("a", outline, quarterTurns = 1, correction = false, id = "p", reduceGlare = true)
        assertEquals(LoadResult.Loaded(Draft(pages = listOf(page), format = PageFormat.Letter)), loaded)
        assertEquals(listOf("a", "draft.json"), files())
    }

    @Test
    fun `a bad shot outline is dropped and shots beyond the limit leave the list`() {
        listOf("a", "b", "c", "d").forEach(::photo)
        val point = Point(0.5, 0.5)
        val collapsed = Quad(point, point, point, point)
        val shots = listOf(Shot("b", collapsed), Shot("c", outline), Shot("d"))
        loadedStore().save(Draft(pages = listOf(Page("a", shots = shots))))

        val loaded = DraftStore(folder).load()

        val expected = Page("a", shots = listOf(Shot("b"), Shot("c", outline)))
        assertEquals(LoadResult.Loaded(Draft(pages = listOf(expected))), loaded)
        // Removed by the next clean-up, after the shortened list was read.
        assertEquals(listOf("a", "b", "c", "draft.json"), files())
    }

    @Test
    fun `a shot name that leads outside the folder is refused`() =
        assertKept("{\"version\":3,\"pages\":[{\"photo\":\"a\",\"shots\":[{\"photo\":\"../outside\"}]}]}")

    @Test
    fun brokenJsonIsLeftUntouched() = assertKept("{\"version\":1,\"pages\":[")

    @Test
    fun unknownVersionIsLeftUntouched() = assertKept("{\"version\":7,\"pages\":[],\"added\":true}")

    @Test
    fun missingVersionIsLeftUntouched() = assertKept("{\"pages\":[]}")

    @Test
    fun invalidValuesAreLeftUntouched() {
        assertKept("{\"version\":1,\"format\":{\"type\":\"custom\",\"widthMm\":1.0,\"heightMm\":100.0}}")
        assertKept("{\"version\":1,\"pages\":[{\"photo\":\"../outside\"}]}")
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

    private val trash by lazy { File(temporary.root, "scans/.trash-1") }

    private val missing by lazy { File(temporary.root, "missing") }

    @Test
    fun `name and creation time survive a restart`() {
        val draft = Draft(name = "Rhinluch", created = 1_700_000_000_000)

        loadedStore().save(draft)

        assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
    }

    @Test
    fun `a draft of version 4 loads without retyping, and the approval is stored`() {
        photo("a")
        json.writeText("{\"version\":4,\"name\":\"n\",\"pages\":[{\"photo\":\"a\"}]}")

        assertEquals(LoadResult.Loaded(Draft(pages = listOf(Page("a")), name = "n")), DraftStore(folder).load())

        val approval = Rebuild("key", listOf(Box(0.1, 0.1, 0.2, 0.2)))
        val draft = Draft(pages = listOf(Page("a", rebuild = approval)))
        loadedStore().save(draft)

        assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
    }

    @Test
    fun `a draft of version 5 loads without filling, and the switch is stored`() {
        photo("a")
        json.writeText("{\"version\":5,\"pages\":[{\"photo\":\"a\"}]}")

        assertEquals(LoadResult.Loaded(Draft(pages = listOf(Page("a")))), DraftStore(folder).load())

        val draft = Draft(pages = listOf(Page("a", fillBackground = true)))
        loadedStore().save(draft)

        assertEquals(LoadResult.Loaded(draft), DraftStore(folder).load())
    }

    @Test
    fun `a draft of the version before loads without name and time`() {
        photo("a")
        json.writeText("{\"version\":3,\"format\":{\"type\":\"a5\"},\"pages\":[{\"photo\":\"a\"}]}")

        val loaded = DraftStore(folder).load()

        val expected = Draft(pages = listOf(Page("a")), format = PageFormat.A5, name = null, created = 0)
        assertEquals(LoadResult.Loaded(expected), loaded)
    }

    @Test
    fun `a look at the scan deletes nothing and does not allow to save`() {
        loadedStore().save(Draft(format = PageFormat.A5))
        photo("unused")
        val store = DraftStore(folder)

        assertEquals(LoadResult.Loaded(Draft(format = PageFormat.A5)), store.peek())

        assertEquals(listOf("draft.json", "unused"), files())
        assertThrows(IllegalStateException::class.java) { store.save(Draft()) }
    }

    @Test
    fun `a new scan gets its folder and first draft, an existing one is not replaced`() {
        val store = DraftStore(missing)
        assertEquals(LoadResult.Gone, store.load())

        store.create(Draft(created = 7))
        assertThrows(IOException::class.java) { DraftStore(missing).create(Draft()) }

        assertEquals(LoadResult.Loaded(Draft(created = 7)), DraftStore(missing).load())
    }

    @Test
    fun `deleting removes the folder, also of an unreadable scan`() {
        photo("a")
        json.writeText("broken")

        loadedStore().deleteAll(trash)

        assertFalse(folder.exists())
        assertFalse(trash.exists())
    }

    @Test
    fun `a delete that cannot move the folder keeps everything`() {
        photo("a")
        loadedStore().save(Draft(pages = listOf(Page("a"))))
        val blocked = temporary.newFile("blocked")
        val store = loadedStore()

        assertThrows(IOException::class.java) { store.deleteAll(File(blocked, "trash")) }

        assertEquals(listOf("a", "draft.json"), files())
    }

    @Test
    fun `nothing that is written after a delete brings the folder back`() {
        val store = loadedStore()
        store.save(Draft(pages = listOf(Page("a"))))
        store.deleteAll(trash)

        assertThrows(IllegalStateException::class.java) { store.save(Draft()) }
        assertThrows(IOException::class.java) { store.writePhoto("p", "photo".byteInputStream()) }
        assertThrows(IOException::class.java) { store.writeReading("a", PageReading("key")) }

        assertFalse(folder.exists())
    }

    @Test
    fun `a photo is on the disk before the scan can refer to it`() {
        val folder = File(temporary.root, "synced").apply { mkdirs() }
        val synced = mutableListOf<Long>()
        val store = DraftStore(folder, sync = { synced += it.channel.size() })
        store.load()

        store.writePhoto("p.jpg", "photo".byteInputStream())

        assertEquals(listOf(5L), synced)
        assertFalse(File(folder, "draft.json").exists())
    }
}
