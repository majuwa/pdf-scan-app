## Why
The exported PDF holds images only, so nothing can be searched or copied.

## What Changes
- On-device OCR of every rendered page (bundled ML Kit, Latin script, behind an `OcrEngine` interface).
- The PDF writer adds an invisible text layer at the word positions.

Out of scope: LLM reading, glare detection, review report, editing recognised text, PDF import, dewarping, non-Latin scripts.

## Capabilities
### New Capabilities
- `text-recognition`: reads the words of a page on the device.
### Modified Capabilities
- `pdf-export`: the file carries an invisible text layer.

## Impact
New dependency `com.google.mlkit:text-recognition` (the Android SDK has no OCR). APK grows. ML Kit brings network permissions and usage reporting through `com.google.android.datatransport`; both are removed from the merged manifest.
