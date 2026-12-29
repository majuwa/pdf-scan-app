## 1. Storage
- [x] 1.1 `Draft.name`, `Draft.created`, version raised; tests: older versions load, a round trip keeps both
- [x] 1.2 `DraftStore.peek`, `create`, `deleteAll`, `LoadResult.Gone`; no other call creates the folder; tests: `peek` deletes nothing and keeps `writable`, a late write after a delete fails and makes no folder, a failed move keeps everything
- [x] 1.3 `ScanState.Deleted`, `ScanSession.deleteAll`; tests with a controlled lane: import, capture, `storeReading` and `storeModelPage` that end after a delete store nothing; an unreadable scan can be deleted
- [x] 1.4 Remove `newScan`; keep its race tests, rewritten for delete
## 2. Library
- [x] 2.1 `ScanLibrary`; tests: a folder as an older version left it is listed and opened with every file byte for byte unchanged, order, damaged scan, reuse of an empty scan, rename of a scan that is not open, delete touches no other folder, trash is cleared, ids with path parts are refused
- [x] 2.2 Two callers of `session(id)` at the same time get one instance; test
## 3. Wiring
- [x] 3.1 `OpenScan`, `SharedScan`, `ScanViewModel`; jobs keep their scan; `CAPTURE_SCAN_KEY` with the fallback `scan`; second `FileProvider` path; tests for the capture routing in plain Kotlin
- [x] 3.2 `ReadingRun` with a target; tests: reading of scan A while B is open, consent for A after opening B is declined, a delete stops the requests
- [x] 3.3 `SecondActivityTest`: both activities share the session of one scan; new case: the first activity deletes, the second shows the list (compiled, not run)
## 4. UI
- [x] 4.1 Library screen, rename and delete dialogs, new entry points, English and German, TalkBack labels
- [x] 4.2 `exportFileName` with tests
- [x] 4.3 Device test: start with a prepared `files/scan`, open, make a second scan, go back, delete the second; `FileProvider` gives a URI for a file in `scans/<id>/` (written as `LibraryDeviceTest` against the library, compiled, not run)
## 5. Finish
- [x] 5.1 README, CLAUDE.md (device tests remove all scans), `docs/architecture.md`, `docs/roadmap.md`, `docs/test-plan.md`: rows for an update with an existing scan and for a delete during export
- [x] 5.2 Full gate and `assembleRelease`
