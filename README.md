# PdfScan

Turns camera photos or imported scans of magazine and book pages into a clean, searchable PDF.

Status: first version. Tested on an emulator with generated pages and with real magazine pages, on which not all colour checks are met. Checks on a phone are still open.

## Features
- Take page photos with the phone's camera app, or add existing photos.
- The outline of a new page is suggested when a light page lies completely on a darker, plain surface; curved top and bottom edges are traced too.
- Correct the four corners, follow a curved page with the handle in the middle of the top and bottom edge (the page is flattened), split a double page into two pages, and turn pages in 90° steps. A strip of 0.4% at each side of the outline is left out, so that the table around the page does not show.
- Straighten to A4, A5, US Letter or a custom size (50 to 500 mm per side), one format per scan.
- Remove colour cast and uneven light by using the paper white; can be switched off per page.
- Reorder and delete pages. The current scan survives an app restart.
- Export all pages as one PDF to a location you choose.
- The PDF can be searched and copied: the text is read on the device (Latin script, no key, no network) and placed invisibly over the page. If a page cannot be read, you are told and can export without text.
- Review report: per page the areas under glare and the words that are uncertain (under glare or recognised with low confidence), with their line. It can be shared as plain text.
- "Reduce glare" lowers mild sheen inside a glare area. It is off until you switch it on for a page. Nothing is filled in.
- Runs on the device, asks for no permission, in English and German. Needs Android 15 or newer.

## Limits
- The suggested outline was tested on generated pictures only, not on real photos. No suggestion is made for dark pages, busy or colourful surfaces, a page that covers less than half of the photo or reaches its edge, a page with a dark or coloured part at its border (also a spread with a photo on one side) or curved left and right edges; then set the outline by hand. A plain double page is suggested as one outline. A large light box on a dull, dark page that fills the photo can still be taken for the page, and a part of a page in the colour of the surface is cut off.
- Curves are flattened from the top and bottom edge only; text lines are not analysed.
- Glare detection was tested on generated pictures only and its thresholds are untuned. Bright printed areas, such as white boxes on tinted paper, can be listed as glare. "Reduce glare" leaves sharply bounded areas and areas without raised print alone, but can still darken a printed area that looks like sheen; check the result. It does little on paper near white, where it fades out before clipping. Washed-out areas that are not brighter than the paper are missed; on very bright paper the report says that glare could not be judged. Destroyed areas stay as they are.
- The report cannot list words that were not recognised at all, only the glare area over them. Words cannot be edited.
- Recognised text cannot be checked or edited, and can hold errors. Only Latin script is read. Text that does not run horizontally on the page is placed poorly.
- The bundled recognition model makes the release APK about 33 MB (all three ABIs; 32-bit x86 is not supported).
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

The unit tests also check a generated PDF with `qpdf`, `pdfinfo` and `pdftotext` (poppler), and skip these checks where the tools are not installed. CI installs them.

CI also builds the release variant and checks that R8 kept the constructors of the ML Kit registrars, requires 50 % line coverage from the unit tests (`./gradlew koverVerifyDebug`), and runs the device tests on emulators with Android 15 (API 35, the minimum) and Android 17 (API 37, the target).

`connectedDebugAndroidTest` uninstalls the app afterwards, which deletes the current scan on that device.

## Privacy
The app has no network permission. ML Kit's usage reporting and the network permissions it asks for are removed from the manifest; a test checks this. Third-party notices are in [NOTICE](NOTICE).

## Docs
- [Architecture](docs/architecture.md)
- [Test plan](docs/test-plan.md)
- [Roadmap and open decisions](docs/roadmap.md)
- [Research](docs/research.md)
- [Findings from the manual restoration](docs/scan-restoration-brief.md)
