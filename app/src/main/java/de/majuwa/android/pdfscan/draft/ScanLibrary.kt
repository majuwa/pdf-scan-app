package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The id and folder name of the scan from before there were several. */
const val FIRST_SCAN_ID = "scan"

private const val SCANS_FOLDER = "scans"
private const val ID_PREFIX = "scan-"
private const val TRASH_PREFIX = ".trash-"
private const val LAST_FILE = "open"
private const val MAX_NAME = 80

/** What the list shows of one scan. */
data class ScanSummary(
    val id: String,
    val name: String?,
    /** Epoch milliseconds, 0 when it is not known. */
    val created: Long,
    /** Epoch milliseconds of the last stored change. */
    val changed: Long,
    val pages: Int,
    val first: Page?,
    val format: PageFormat,
    val readable: Boolean,
    /** Whether a photo is being asked of a camera. */
    val awaitsPhoto: Boolean = false,
)

/** [text] as the name of a scan, or null when nothing is left of it. */
fun validName(text: String): String? {
    val cut = text.filterNot { it.isISOControl() }.trim().take(MAX_NAME)
    // Half of a character outside the basic plane is not one.
    return cut.dropLastWhile { it.isHighSurrogate() }.trim().ifEmpty { null }
}

/**
 * All scans below [root], and one [ScanSession] for each that was asked for. A session is never
 * replaced and an id is never used again, so that work which holds a session stays with its scan.
 * The scan from before there were several stays in the folder `scan`; the others are in `scans/<id>`.
 */
class ScanLibrary(
    private val root: File,
    private val newSession: (DraftStore) -> ScanSession,
    // One thread at a time, and nothing in a block suspends, so two new scans cannot be made at once.
    private val lane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val scans = File(root, SCANS_FOLDER)
    private val sessions = ConcurrentHashMap<String, ScanSession>()

    private fun folder(id: String): File? =
        when {
            id == FIRST_SCAN_ID -> File(root, id)
            isPlainName(id) && id.startsWith(ID_PREFIX) -> File(scans, id)
            else -> null
        }

    /** The session of the scan [id], or null when no scan can have this id. */
    fun session(id: String): ScanSession? {
        val folder = folder(id) ?: return null
        return sessions.computeIfAbsent(id) { newSession(DraftStore(folder)) }
    }

    /** [owner] is gone; see [ScanSession.abandonCapture]. */
    fun abandonCaptures(owner: Any) {
        sessions.values.forEach { it.abandonCapture(owner) }
    }

    fun photoFile(
        id: String,
        name: String,
    ): File? = folder(id)?.let { File(it, name) }

    /** All scans, the most recently changed first. A damaged one is listed, not hidden. */
    suspend fun list(): List<ScanSummary> = withContext(lane) { summaries() }

    /**
     * The id of an empty scan: an unused one that has nothing but its empty draft, else a new one.
     * A used-again one gets the date and page format of a new one.
     */
    suspend fun create(): String {
        val id = withContext(lane) { emptyScan() }
        val session = checkNotNull(session(id))
        session.load()
        session.edit { if (it.pages.isEmpty()) it.copy(created = now(), format = Draft().format) else it }
        return id
    }

    /** The scan to show first: the one opened last, else the newest, else a new one. */
    suspend fun startId(): String =
        withContext(lane) {
            val listed = summaries()
            val last =
                try {
                    File(scans, LAST_FILE).readText()
                } catch (ignored: IOException) {
                    null
                }
            listed.firstOrNull { it.id == last }?.id ?: listed.firstOrNull()?.id ?: emptyScan()
        }

    /** Remembers [id] for [startId]. When that fails, only the scan shown next time differs. */
    suspend fun opened(id: String) {
        withContext(lane) {
            try {
                Files.createDirectories(scans.toPath())
                val temporary = File(scans, "$LAST_FILE.tmp")
                temporary.writeText(id)
                Files.move(temporary.toPath(), File(scans, LAST_FILE).toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (ignored: IOException) {
                // The newest scan is shown instead.
            }
        }
    }

    /** Gives the scan [id] a name, or takes it away with a blank [name]. */
    suspend fun rename(
        id: String,
        name: String,
    ) {
        val session = session(id) ?: return
        session.load()
        session.edit { it.copy(name = validName(name)) }
    }

    /** Removes the scan [id] with all its files, and nothing else. */
    suspend fun delete(id: String) {
        val session = session(id) ?: return
        session.load()
        session.deleteAll(File(scans, TRASH_PREFIX + UUID.randomUUID()))
    }

    /** Removes what deletes that were interrupted left behind. */
    suspend fun clearTrash() {
        withContext(lane) {
            scans
                .listFiles()
                .orEmpty()
                .filter { it.name.startsWith(TRASH_PREFIX) }
                .forEach { it.deleteRecursively() }
        }
    }

    private fun ids(): List<String> {
        val others =
            scans
                .listFiles()
                .orEmpty()
                .filter { it.isDirectory && it.name.startsWith(ID_PREFIX) }
                .map { it.name }
        // A folder without any file holds nothing to lose and is no scan.
        return (listOf(FIRST_SCAN_ID) + others).filter { !folder(it)?.list().isNullOrEmpty() }
    }

    private fun summaries(): List<ScanSummary> =
        ids()
            .mapNotNull(::summary)
            .sortedWith(
                compareByDescending<ScanSummary> { it.changed }.thenByDescending { it.created }.thenBy { it.id },
            )

    private fun summary(id: String): ScanSummary? {
        val folder = folder(id) ?: return null
        // A loaded session knows its scan; reading the files is for the others.
        val (readable, draft) =
            when (val state = sessions[id]?.state?.value) {
                is ScanState.Ready -> {
                    true to state.draft
                }

                ScanState.Unreadable -> {
                    false to Draft()
                }

                ScanState.Deleted -> {
                    return null
                }

                ScanState.Loading, null -> {
                    when (val result = DraftStore(folder).peek()) {
                        is LoadResult.Loaded -> true to result.draft
                        LoadResult.NoFile -> true to Draft()
                        LoadResult.Unreadable -> false to Draft()
                        LoadResult.Gone -> return null
                    }
                }
            }
        val stored = File(folder, "draft.json").lastModified()
        return ScanSummary(
            id = id,
            name = draft.name,
            created = draft.created,
            changed = if (stored > 0) stored else folder.lastModified(),
            pages = draft.pages.size,
            first = draft.pages.firstOrNull(),
            format = draft.format,
            readable = readable,
            awaitsPhoto = draft.pendingCapture != null,
        )
    }

    private fun emptyScan(): String {
        val unused =
            summaries().firstOrNull { scan ->
                // Only the draft: a photo that is being imported or taken is a use of the scan.
                scan.readable &&
                    scan.pages == 0 &&
                    scan.name == null &&
                    !scan.awaitsPhoto &&
                    folder(scan.id)?.list()?.singleOrNull() == "draft.json"
            }
        if (unused != null) return unused.id
        val id = ID_PREFIX + UUID.randomUUID()
        DraftStore(File(scans, id)).create(Draft(created = now()))
        return id
    }
}
