package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.text.PageReading
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val DRAFT_FILE = "draft.json"
private const val TEMPORARY_FILE = "draft.json.tmp"

private fun readingName(page: String) = "reading-$page.json"

/** What [DraftStore.load] found. */
sealed interface LoadResult {
    data class Loaded(
        val draft: Draft,
    ) : LoadResult

    /** Nothing was stored yet. */
    data object NoFile : LoadResult

    /** The stored scan is damaged or from an unknown version. It is kept as it is. */
    data object Unreadable : LoadResult
}

/** Only the version, which decides whether the rest can be read. */
@Serializable
private data class Header(
    val version: Int,
)

/** Whether [name] is a file name that cannot lead out of its folder. */
internal fun isPlainName(name: String): Boolean =
    name.isNotEmpty() && name != "." && name != ".." && name == File(name).name

/**
 * Keeps the draft and its photos in [folder]. Saving is possible only after [load] could read the
 * stored scan, or after [newScan], so that an unreadable scan is never overwritten.
 * Not safe for concurrent use.
 */
class DraftStore(
    private val folder: File,
    // Returns when the written bytes are on the disk.
    private val sync: (FileOutputStream) -> Unit = { it.fd.sync() },
    // A file that cannot be deleted stays and is tried again after the next load.
    private val delete: (File) -> Unit = { it.delete() },
) {
    private val json = Json { encodeDefaults = true }
    private val headerJson = Json { ignoreUnknownKeys = true }
    private val draftFile = File(folder, DRAFT_FILE)
    private var writable = false

    /** The file of the photo with the name [name]. */
    fun photoFile(name: String): File = File(folder, name)

    /** Copies [input] into the photo [name]. It is on the disk before a saved scan can refer to it. */
    fun writePhoto(
        name: String,
        input: InputStream,
    ) {
        Files.createDirectories(folder.toPath())
        FileOutputStream(photoFile(name)).use {
            input.copyTo(it)
            sync(it)
        }
    }

    /** Reads the stored scan and, only when that worked, deletes the files that it does not use. */
    fun load(): LoadResult {
        writable = false
        if (!draftFile.exists()) {
            writable = true
            return LoadResult.NoFile
        }
        val draft = read() ?: return LoadResult.Unreadable
        writable = true
        val readings = draft.pages.map { readingName(it.id) }
        deleteAllBut(draft.pages.map { it.photo } + listOfNotNull(draft.pendingCapture) + readings)
        return LoadResult.Loaded(draft)
    }

    /** Stores [draft] in one step: the file holds either the old or the new scan. */
    fun save(draft: Draft) {
        check(writable) { "The stored scan must not be overwritten" }
        write(draft)
    }

    /** Stores an empty scan first and then deletes the photos of the old one. */
    fun newScan(): Draft {
        val empty = Draft()
        write(empty)
        writable = true
        deleteAllBut(emptyList())
        return empty
    }

    /** The stored reading of the page [id], or null when there is none or it is damaged. */
    fun readReading(id: String): PageReading? {
        val file = File(folder, readingName(id))
        if (!isPlainName(file.name) || !file.isFile) return null
        return try {
            json.decodeFromString<PageReading>(file.readText())
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    /** Stores the reading of the page [id] in one step. */
    fun writeReading(
        id: String,
        reading: PageReading,
    ) {
        val name = readingName(id)
        if (!isPlainName(name)) return
        Files.createDirectories(folder.toPath())
        val temporary = File.createTempFile("reading-", ".tmp", folder)
        try {
            FileOutputStream(temporary).use {
                it.write(json.encodeToString(reading).toByteArray())
                sync(it)
            }
            replace(temporary, File(folder, name))
        } finally {
            temporary.delete()
        }
    }

    fun deleteReading(id: String) {
        val file = File(folder, readingName(id))
        if (isPlainName(file.name) && file.isFile) delete(file)
    }

    private fun read(): Draft? =
        try {
            val text = draftFile.readText()
            val version = headerJson.decodeFromString<Header>(text).version
            // Older versions lack only optional fields: page ids, curved edges and the glare reduction.
            if (version in 1..Draft.VERSION) {
                json.decodeFromString<Draft>(text).takeIf(::isUsable)?.let(::repaired)
            } else {
                null
            }
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalArgumentException) {
            // Damaged JSON (SerializationException) or a value that the types reject.
            null
        }

    /** Whether the pages can be told apart and no name leads outside the folder. */
    private fun isUsable(draft: Draft): Boolean {
        val names = draft.pages.map { it.photo } + listOfNotNull(draft.pendingCapture)
        val uniqueIds = draft.pages.distinctBy { it.id }.size == draft.pages.size
        return names.all(::isPlainName) && uniqueIds
    }

    /** One bad outline must not cost the whole scan: that page gets the default one. */
    private fun repaired(draft: Draft): Draft {
        val pages = draft.pages.map { if (it.outline.isValid()) it else it.copy(outline = Quad.DEFAULT) }
        return draft.copy(pages = pages, version = Draft.VERSION)
    }

    private fun write(draft: Draft) {
        Files.createDirectories(folder.toPath())
        val temporary = File(folder, TEMPORARY_FILE)
        FileOutputStream(temporary).use {
            it.write(json.encodeToString(draft).toByteArray())
            sync(it)
        }
        replace(temporary, draftFile)
    }

    private fun replace(
        source: File,
        target: File,
    ) {
        Files.move(
            source.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun deleteAllBut(used: List<String>) {
        val keep = used.toSet() + DRAFT_FILE
        val unused = folder.listFiles().orEmpty().filter { it.isFile && it.name !in keep }
        unused.forEach(delete)
    }
}
