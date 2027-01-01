## Context

The app held one scan in `files/scan`. Builds on `in-app-camera` and `multi-shot-merge`: draft version 3, all files of a page are `Page.photos`.

## Decisions

1. **One session per scan, no switching session.** `ScanLibrary` (package `draft`, no Android) keeps one `ScanSession` per scan id for the life of the process. Every job holds the session it started with. All present guarantees (single lane, stored before visible, one capture, load once) hold per scan without change. A session is never replaced; after a delete it stays in the map as deleted. Ids are never reused.

2. **Folders.** New scans: `files/scans/<id>/` with `id = "scan-<UUID>"`. The present scan stays in `files/scan/` and has the fixed id `scan`. Nothing is moved, so there is no migration that can fail, and a camera app that still holds a URI into that folder can finish. `ScanLibrary(root: File)` gets `filesDir`:
   - `folder("scan") = root/scan`; other ids: `root/scans/<id>`, only if `isPlainName(id)` and the id starts with `scan-`.
   - Listed: `root/scan` if it holds any file, and every folder in `root/scans` whose name starts with `scan-`.

3. **Draft fields.** `name: String? = null`, `created: Long = 0` (epoch milliseconds, 0 = unknown). Raise `Draft.VERSION`. `ScanLibrary.validName(text)`: control characters removed, trimmed, at most 80 characters, empty means null.

4. **Store.** `DraftStore` changes:
   - `peek(): LoadResult` reads and validates without deleting files and without changing `writable`.
   - `newScan()` is removed. `create(draft)` makes the folder and writes the first draft; it fails if a draft exists.
   - `load()` returns the new `LoadResult.Gone` when the folder is missing. A folder without `draft.json` stays `NoFile`.
   - No other function creates the folder (remove `createDirectories` from `writePhoto`, `writePageFile`, `write`). A late writer to a deleted scan gets an `IOException` instead of bringing the folder back.
   - `deleteAll(trash: File)`: moves the folder to `trash` with `ATOMIC_MOVE`, then deletes `trash` recursively. If only the second step fails, the rest is removed at the next start.

5. **Deleted state.** `ScanState.Deleted` is new. `ScanSession.deleteAll(trash)` waits for `load`, runs on the lane, calls the store, then sets `Deleted`. `draftOrNull()` is null then, so readings, answers, captures and imports that arrive late do nothing. `importOne` already counts an `IOException` as not added. It also works for an unreadable scan.
   When the move fails, the state stays as it was and the `IOException` reaches the caller.

6. **ScanLibrary API**, all disk work on its own `Dispatchers.IO.limitedParallelism(1)`:
   - `session(id): ScanSession` from a `ConcurrentHashMap` (`computeIfAbsent`), built by an injected factory `(DraftStore) -> ScanSession`.
   - `suspend fun list(): List<ScanSummary>` newest change first. A loaded session is asked for its state, else `peek()`. A damaged scan is listed as unreadable, never hidden.
   - `suspend fun create(): String` returns the newest readable scan that has no page, no name and no pending capture, else a new one with `created = now()`.
   - `suspend fun rename(id, name)`: `session(id).load()`, then `edit { it.copy(name = validName(name)) }`.
   - `suspend fun delete(id)`: `load()`, then `deleteAll(root/scans/.trash-<UUID>)`.
   - `suspend fun startId(): String`: the last opened scan if it is still listed, else the newest, else `create()`.
   - `suspend fun opened(id)`: writes the id to `root/scans/open` (temporary file, atomic move). A failure is ignored: it only decides what is shown next time.
   - `suspend fun clearTrash()`: once per process, removes `root/scans/.trash-*` only.
   ```kotlin
   data class ScanSummary(
       val id: String,
       val name: String?,
       val created: Long,
       val changed: Long,      // lastModified of draft.json
       val pages: Int,
       val first: Page?,
       val format: PageFormat,
       val readable: Boolean,
   )
   ```

7. **OpenScan** (package `ui`) bundles what belongs to one scan: `id`, `session`, `images: PageImages`, `exporter: PdfExporter`, `reports: ReportBuilder`, `pages: SessionPages`. `SharedScan` keeps the process-wide parts (renderer, OCR engine, settings, client, `ReadingRun`) and a map of `OpenScan` by id. `exporter.deleteLeftovers()` still runs once per process.

8. **ViewModel.** Each activity has its own open scan: `openScan: StateFlow<OpenScan?>`, id kept in `SavedStateHandle["scan"]`.
   - `scan` follows `openScan` with `flatMapLatest { it?.session?.state ?: flowOf(ScanState.Loading) }`.
   - `open(id)`: declines an AI question, stops the report, closes the editor, `session.load()`, sets `openScan`, `opened(id)`, shows `Screen.Pages`.
   - `change`, `takePhoto`, `captureFinished`, `importPhotos` and `export` read `openScan.value` once at the start and use that object to the end.
   - When the open scan becomes `Deleted` (also through another activity), the library is shown with a message.
   - `ReportRun` is made per open scan; stop the old one first.

9. **Captures.** Next to `CAPTURE_KEY`, `CAPTURE_SCAN_KEY` is saved with the scan id. The result goes to `library.session(thatId)` after `load()`, whatever scan is open by then. Without a saved id (state from before the update) it is `scan`. The editor opens only if that scan is still open. The result for a deleted scan is `Nothing`. `onCleared` abandons captures in every session where this ViewModel started one. The in-app camera follows the same rule: the session is taken when the camera opens.

10. **AI reading.** Still one run per process. `ReadingRun.start(target: ReadingTarget)` with `ReadingTarget(scanId, job: ReadingJob, pageIds)`. States other than `Idle` carry `scanId`. `consent()` uses the target of the question. In another scan the panel says that another scan is being read, offers cancel, and disables start. Before a delete, `ReadingRun.cancel()` is called if it runs for that scan. After the delete, `isCurrent` is false, so nothing more is sent.

11. **Export during a delete.** In the same activity the export dialog is modal. If a second activity deletes the scan, the export fails with the existing message and leaves no file.

12. **FileProvider.** Keep `path="scan/"` and add `<files-path name="scans" path="scans/" />`. The provider stays not exported, with a grant per file.

13. **UI.** The app still starts in the last opened scan. `Screen.Library` is reached with a new button at the start of the page list's top bar; back returns to the open scan. A row has the thumbnail of the first page, name (else "Scan of <date>", else "Scan"), page count and date of the last change, rename and delete. A floating or bottom button makes a new scan. Deleting asks for confirmation with name and page count. While photos are imported, the library button is disabled. "New scan" in the page list opens a new scan without a question and is disabled when the open one is empty.
    An unreadable scan shows its text with "New scan" and "Scans"; its photos are removed only by deleting that entry.
    If the open scan was deleted, back from the library is disabled until one is opened or made.

14. **Thumbnails.** `PageImages` takes a shared `LruCache`. Library rows use `library.photoFile(id, name)`. Photo names are UUIDs, so keys do not collide.

15. **File name.** `exportFileName(name, date)` in plain Kotlin: the name with `/ \ : * ? " < > |` and control characters replaced by `_`, leading and trailing dots and spaces removed, plus `.pdf`; without a usable name "Scan <date>.pdf" as today.

## Risks
- Photos of all scans stay until the user deletes them, so storage grows. The list does not show sizes.
- A crash between copying a first photo and storing its page leaves a file that the next load of that scan removes, as today.

## As built
Where the code differs from the decisions above:

- **Saved scan ids (decision 8).** Reading `openScan.value` at the start of a job is not enough for the photo picker and the file dialog: their results can arrive after the process was stopped, before any scan is open again. The id is therefore saved when they are launched (`pickScan`, `exportScan`), like `captureScan`, with the same fallback `scan`.
- **Where the logic lives (decisions 7 and 8).** `LibraryRun` (no Android) holds the open scan and the list of one activity, `ExportRun` the export, `SharedScan.kt` `OpenScan` and what the process shares. There is no `SessionPages` field in `OpenScan`; it is part of its `ReadingTarget`.
- **Activity state (decision 8).** The open scan and its state are set together on the main thread instead of with `flatMapLatest`, so the screen never combines one scan with the pictures of another.
- **Listing (decision 2).** Also a folder in `scans` is listed only if it holds a file.
- **Reuse of an empty scan (decision 6).** Only when its folder holds nothing but the draft, so that a scan into which a first photo is being copied is not given out as new.
- **Camera (decision 9).** `CameraRun.shoot` takes the open session when the shutter is pressed; the open scan cannot change while the camera screen is shown, except by a delete. `onCleared` abandons the captures of this ViewModel in all sessions (`ScanLibrary.abandonCaptures`).
- **Export of a deleted scan.** It is run with no pages, so that the exporter removes the empty document that the dialog made.
- **List of scans.** It is also read again when the activity is resumed.

Not verified: nothing of this ran on a device or emulator. The device tests were only compiled, so the `FileProvider` path, the atomic move on Android and the screens are untested there.

## After the review
- The answer of the photo picker leaves the target of the choice in place, so that a second answer goes to the same scan. Photos picked for a deleted scan are reported as not added.
- A new scan is built in a `.trash-new-` folder and moved into place, so that a failed write leaves no entry.
- A scan that is deleted while it is opened is not shown. An empty scan that is used again gets the date and format of a new one.