package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.Quad
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.text.PageReading
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val DRAFT_FILE = "draft.json"
private const val TEMPORARY_FILE = "draft.json.tmp"

private fun readingName(page: String) = "reading-$page.json"

private fun modelName(page: String) = "model-$page.json"

/** What [DraftStore.load] found. */
sealed interface LoadResult {
    data class Loaded(
        val draft: Draft,
    ) : LoadResult

    /** Nothing was stored yet. */
    data object NoFile : LoadResult

    /** The stored scan is damaged or from an unknown version. It is kept as it is. */
    data object Unreadable : LoadResult

    /** The folder of the scan is not there: it was deleted. */
    data object Gone : LoadResult
}

/** Only the version, which decides whether the rest can be read. */
@Serializable
private data class Header(
    val version: Int,
)

/** Whether [name] is a file name that cannot lead out of its folder. */
internal fun isPlainName(name: String): Boolean =
    name.isNotEmpty() && name != "." && name != ".." && name == File(name).name

/** Whether the pages can be told apart and no name leads outside the folder. */
private fun isUsable(draft: Draft): Boolean {
    val names = draft.pages.flatMap { it.photos } + listOfNotNull(draft.pendingCapture)
    val uniqueIds = draft.pages.distinctBy { it.id }.size == draft.pages.size
    return names.all(::isPlainName) && uniqueIds
}

/** Moves [source] over [target] in one step. */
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

/**
 * Keeps the draft of one scan and its photos in [folder]. Saving is possible only after [load] could
 * read the stored scan, or after [create], so that an unreadable scan is never overwritten.
 * Only [create] makes the folder: whatever is written after a delete fails and leaves nothing.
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
        FileOutputStream(photoFile(name)).use {
            input.copyTo(it)
            sync(it)
        }
    }

    /** Reads the stored scan and, only when that worked, deletes the files that it does not use. */
    fun load(): LoadResult {
        writable = false
        val result = peek()
        writable = result is LoadResult.Loaded || result == LoadResult.NoFile
        if (result is LoadResult.Loaded) {
            val draft = result.draft
            val readings = draft.pages.flatMap { listOf(readingName(it.id), modelName(it.id)) }
            deleteAllBut(draft.pages.flatMap { it.photos } + listOfNotNull(draft.pendingCapture) + readings)
        }
        return result
    }

    /** Reads the stored scan and changes nothing. */
    fun peek(): LoadResult =
        when {
            !folder.isDirectory -> LoadResult.Gone
            !draftFile.exists() -> LoadResult.NoFile
            else -> read()?.let(LoadResult::Loaded) ?: LoadResult.Unreadable
        }

    /** Stores [draft] in one step: the file holds either the old or the new scan. */
    fun save(draft: Draft) {
        check(writable) { "The stored scan must not be overwritten" }
        write(draft)
    }

    /** Makes the folder of a new scan and stores [draft] as its first one. Fails when a scan is there. */
    fun create(draft: Draft) {
        Files.createDirectories(folder.toPath())
        if (draftFile.exists()) throw FileAlreadyExistsException(draftFile.path)
        write(draft)
        writable = true
    }

    /**
     * Removes the folder with everything in it. It is moved to [trash] in one step first, so that
     * the scan is either complete or gone. What cannot be deleted stays in [trash].
     */
    fun deleteAll(trash: File) {
        if (folder.exists()) {
            trash.absoluteFile.parentFile?.let { Files.createDirectories(it.toPath()) }
            Files.move(folder.toPath(), trash.toPath(), StandardCopyOption.ATOMIC_MOVE)
            // Also what stays is no scan any more; it is removed at the next start.
            trash.deleteRecursively()
        }
        writable = false
    }

    /** The stored reading of the page [id], or null when there is none or it is damaged. */
    fun readReading(id: String): PageReading? = readPageFile(readingName(id))

    /** Stores the reading of the page [id] in one step. */
    fun writeReading(
        id: String,
        reading: PageReading,
    ) = writePageFile(readingName(id), json.encodeToString(reading))

    /** What models read on the page [id], or null when there is nothing or it is damaged. */
    fun readModelPage(id: String): ModelPage? = readPageFile(modelName(id))

    /** Stores what models read on the page [id] in one step. */
    fun writeModelPage(
        id: String,
        page: ModelPage,
    ) = writePageFile(modelName(id), json.encodeToString(page))

    /** Removes everything that was read on the page [id]. */
    fun deleteReading(id: String) {
        listOf(readingName(id), modelName(id)).forEach {
            val file = File(folder, it)
            if (isPlainName(file.name) && file.isFile) delete(file)
        }
    }

    private inline fun <reified T> readPageFile(name: String): T? {
        val file = File(folder, name)
        if (!isPlainName(file.name) || !file.isFile) return null
        return try {
            json.decodeFromString<T>(file.readText())
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    private fun writePageFile(
        name: String,
        text: String,
    ) {
        if (!isPlainName(name)) return
        val temporary = File.createTempFile("reading-", ".tmp", folder)
        try {
            FileOutputStream(temporary).use {
                it.write(text.toByteArray())
                sync(it)
            }
            replace(temporary, File(folder, name))
        } finally {
            temporary.delete()
        }
    }

    private fun read(): Draft? =
        try {
            val text = draftFile.readText()
            val version = headerJson.decodeFromString<Header>(text).version
            // Older versions lack only optional fields: page ids, curved edges, glare reduction,
            // shots and retyping.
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

    /** One bad outline must not cost the whole scan: that page gets the default one. */
    private fun repaired(draft: Draft): Draft {
        val pages = draft.pages.map(::repaired)
        return draft.copy(pages = pages, version = Draft.VERSION)
    }

    /** Shots beyond the limit leave the list only; their files go with the next clean-up. */
    private fun repaired(page: Page): Page =
        page.copy(
            outline = page.outline.takeIf { it.isValid() } ?: Quad.DEFAULT,
            shots =
                page.shots.take(MAX_SHOTS - 1).map { shot ->
                    if (shot.outline?.isValid() == false) shot.copy(outline = null) else shot
                },
        )

    private fun write(draft: Draft) {
        val temporary = File(folder, TEMPORARY_FILE)
        FileOutputStream(temporary).use {
            it.write(json.encodeToString(draft).toByteArray())
            sync(it)
        }
        replace(temporary, draftFile)
    }

    private fun deleteAllBut(used: List<String>) {
        val keep = used.toSet() + DRAFT_FILE
        val unused = folder.listFiles().orEmpty().filter { it.isFile && it.name !in keep }
        unused.forEach(delete)
    }
}
