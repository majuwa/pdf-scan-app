# PdfScan

Turns camera photos or imported scans of magazine and book pages into a clean, searchable PDF.

Status: first version. Tested on an emulator with generated pages and with real magazine pages, on which not all colour checks are met. Checks on a phone are still open.

## Features
- Take page photos with the phone's camera app, or add existing photos.
- Mark each page with four corners and turn it in 90° steps. A strip of 0.4% at each side of the outline is left out, so that the table around the page does not show.
- Straighten to A4, A5, US Letter or a custom size (50 to 500 mm per side), one format per scan.
- Remove colour cast and uneven light by using the paper white; can be switched off per page.
- Reorder and delete pages. The current scan survives an app restart.
- Export all pages as one PDF to a location you choose.
- Runs on the device, asks for no permission, in English and German. Needs Android 15 or newer.

## Limits
- The page outline is set by hand.
- Curved pages stay curved, double pages are not split, and glare is not removed.
- No text recognition yet: the PDF holds images only and is not searchable.
- One scan at a time. No PDF import.
- Pages have at most 300 dpi and 12 megapixels and are never upscaled. Very large photos are reduced while decoding.
- A large bright area without structure, such as sky, can be taken for paper. Switch the correction off for that page.
- If the system stops the app while the PDF is being saved, a partial file can stay at the chosen location.

## Build
Requires the Android SDK (platform 37.1). Set `sdk.dir` in `local.properties`.

```sh
./gradlew assembleDebug
```

## Checks
```sh
./gradlew spotlessCheck detekt lintDebug testDebugUnitTest
./gradlew connectedDebugAndroidTest   # needs an emulator (API 35 or later) or a phone
```

The unit tests also check a generated PDF with `qpdf` and `pdfinfo` (poppler), and skip these checks where the tools are not installed. CI installs them.

CI also builds the release variant, requires 50 % line coverage from the unit tests (`./gradlew koverVerifyDebug`), and runs the device tests on emulators with Android 15 (API 35, the minimum) and Android 17 (API 37, the target).

`connectedDebugAndroidTest` uninstalls the app afterwards, which deletes the current scan on that device.

## Docs
- [Architecture](docs/architecture.md)
- [Test plan](docs/test-plan.md)
- [Roadmap and open decisions](docs/roadmap.md)
- [Research](docs/research.md)
- [Findings from the manual restoration](docs/scan-restoration-brief.md)
