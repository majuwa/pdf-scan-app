## Why
The app holds one scan. Starting another one deletes the first, with its photos and paid readings.

## What Changes
- A list of scans: open, rename, delete, new.
- "New scan" no longer removes anything.
- The existing scan becomes the first entry. Its folder stays where it is.
- A running export, import, capture or AI reading stays with the scan it was started for.

Out of scope: search, folders, sync, backup, moving pages between scans, merging scans, exporting several scans at once, a recycle bin.

## Capabilities
### New Capabilities
- `scan-library`: several scans on the device.
### Modified Capabilities
- `scan-draft`: a new scan keeps the old one; an unreadable scan does not block others.
- `pdf-export`: the suggested file name uses the name of the scan.

## Impact
No new dependency. New classes `ScanLibrary` and `OpenScan`, a new screen, one more `FileProvider` path. `ScanSession.newScan` and `DraftStore.newScan` are removed. Requires the in-app camera change to be merged first.
