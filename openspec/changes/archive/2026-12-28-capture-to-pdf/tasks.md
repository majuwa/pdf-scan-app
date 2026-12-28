# Tasks

"Gate" means `./gradlew spotlessCheck detekt lintDebug testDebugUnitTest` passes with no issues. Run it after every task.

## 1. Setup

- [x] 1.1 Add the `kotlin-serialization` plugin (same version as Kotlin) and `kotlinx-serialization-json` 1.13.0, and `androidx.exifinterface` 1.4.2, to the version catalog and `:app`. Verify: gate and `./gradlew assembleRelease` pass.
- [x] 1.2 Add `androidx.test.ext:junit` 1.3.0 and `androidx.test:runner` 1.7.0 as `androidTestImplementation` and set the instrumentation runner. Verify: `./gradlew assembleDebugAndroidTest` passes.

## 2. Geometry (`imaging`, no Android imports)

- [x] 2.1 Add `Quad` with fractional corner points, default outline, quarter turns, and the check for a convex shape with usable area. Verify: unit tests for crossing, concave, collapsed and valid outlines, and for four turns giving the start value.
- [x] 2.2 Add `PageFormat` (A4, A5, Letter, custom with 50-500 mm) and the orientation and output size rules. Verify: unit tests for portrait, landscape, the 300 dpi cap, the 12 megapixel cap, a small photo, a squeezed page (280 and 320 dpi give 280) and invalid custom sizes.
- [x] 2.3 Add `PageMap` and the homography implementation. Verify: unit tests show that the output corners map to the outline corners for tilted and turned outlines, and that a known perspective is inverted within 0.001.
- [x] 2.4 Add the pixel source interface (copies a rectangle of pixels), an `IntArray` version of it, and a bilinear resampler that fills a band of rows from a `PageMap`. Verify: unit tests with a checkerboard under a known perspective; bands joined together equal one full pass; edge pixels never read outside the image.

## 3. Colour correction (`imaging`, no Android imports)

- [x] 3.1 Add tile statistics and paper candidate selection (design decision 7, steps 1-2), all thresholds in one place. Verify: unit tests with generated pages: blank, text-like, noise photo, gradient photo.
- [x] 3.2 Add the robust fit for the curved, plane and uniform models with clamping. Verify: unit tests recover a known warm falloff within 0.02 for curved and plane, correct paper at 0.62 / 0.52 / 0.38 to neutral, ignore 20% outliers, and stay in the clamped range where there is no paper.
- [x] 3.3 Add the model choice in the order of design decision 7 with the step down after a bad fit, and apply the field to a band of pixels. Verify: unit tests for each row of the model table, for a step down, and for the scenarios in `specs/colour-correction` (half-page photo included); corrected paper has channel differences below 0.02.

## 4. PDF writer (`pdf`, no Android imports)

- [x] 4.1 Add the streaming writer with one JPEG per page and a page size in mm. Verify: unit tests check every cross-reference offset, page count, page order, page size in points, unchanged JPEG bytes, and the same output with `Locale.GERMANY` as default.
- [ ] 4.2 (Skipped at archive time by the owner\'s decision.) Check a generated three-page file with external tools. Verify: `pdfinfo` reports three pages with the right size and no warning, and Preview on macOS opens it. If `qpdf` is installed, `qpdf --check` reports no error.

## 5. Decoding and rendering (`render`)

- [x] 5.1 Add the photo decoder with `BitmapRegionDecoder` (region, power-of-two reduction, sRGB, 24 megapixel limit), the orientation from `androidx.exifinterface`, and a header check with a clear error. The eight orientation mappings and the choice of the reduction are pure functions. Verify: unit tests for all eight mappings and for the reduction, including the memory limit; device tests with a generated JPEG in every orientation, a rotated HEIC made with `sips` from a generated image, and an empty and a broken file.
- [x] 5.2 Add the page renderer: photo, settings and format to a corrected page at a requested size, and which correction was used. Works in bands, one page at a time, can be cancelled, waits at most 60 s for its turn, and releases bitmaps as described in design decision 10. Verify: device test with a generated, tilted, warm-tinted page checks proportions, neutral paper and the reported correction; a second one checks that preview and export size give the same model and field; unit test for the waiting limit.
- [x] 5.3 Add JPEG encoding without metadata. Verify: device test finds no EXIF block in the output of a photo that has GPS data.
- [ ] 5.4 (Skipped at archive time by the owner\'s decision.) Render about 10 real pages before any UI is built. Add a device test that reads photos and a text file with corners from the app's external files folder and writes the results there; it is skipped when the folder is empty. Needs photos from the owner in `testdata/`. Verify: results are viewed next to the originals; model choice, paper neutrality and changed thresholds are noted in `docs/architecture.md`.
- [ ] 5.5 (Skipped at archive time by the owner\'s decision.) Measure render time and peak memory on a real phone with a 12 megapixel photo and a rotated 50 megapixel photo. Verify: numbers are noted in `docs/architecture.md`; below 5 s per A4 page; no out-of-memory error; `getHistoricalProcessExitReasons` shows no `REASON_MEMORY_LIMITER` and no `REASON_OTHER` with "MemoryLimiter" in its description.

## 6. Draft (`draft`)

- [x] 6.1 Add the draft model (pages, order, settings, format, pending capture) and pure functions to add, move, delete and update pages. Verify: unit tests, including moving the first and last page.
- [x] 6.2 Add the store: JSON with a version, atomic write, the three load results of design decision 11, and clean-up only after a successful load. Verify: unit tests in a temporary folder: save and load; unused file removed; pending capture kept; **broken JSON and unknown version leave the JSON and every photo untouched, also after a second load, and saving is refused**; missing file deletes nothing; new scan removes all photos, and an interruption after saving leaves a readable draft.

## 7. App and UI (`ui`)

- [x] 7.1 Add the theme (light, dark, dynamic colour) and day/night window backgrounds. Verify: on the emulator, text and system bar icons are readable in both modes.
- [x] 7.2 Add the `ViewModel` with draft state, saving, and the current screen. Keep the logic in plain classes where possible. Verify: unit tests for state changes; pages survive `adb shell am kill` and a restart.
- [x] 7.3 Build the page list: thumbnails, numbers, earlier/later, delete with confirmation, new scan with confirmation, empty state, "scan cannot be opened" state that offers only a new scan, format choice with custom size. Strings in English and German. Verify: unit tests for the custom size input; every control has a TalkBack label; the scenarios of `specs/scan-draft` pass by hand.
- [x] 7.4 Add photo picking with copying to private storage and a message for unreadable files. Verify: unit test for the import logic with one failing stream; picking three photos adds three pages in order.
- [x] 7.5 Add the `FileProvider` (photo folder only, not exported) and the camera flow: save the pending name before launch, wait for the draft in the callback, check the file header, catch `ActivityNotFoundException`. Verify: unit tests for success, cancel, empty file, no camera app, a result after a restart, and a result before the draft is loaded; by hand with "Don't keep activities" on; no `CAMERA` in the merged manifest.
- [x] 7.6 Build the outline view: photo, four handles with at least 48 dp touch area, magnifier, limits, turn button. Verify: unit tests for the conversion between screen and photo coordinates and for rejected moves; by hand that a corner can be placed exactly.
- [x] 7.7 Build the result view: preview, message about the correction used, switch for correction. Verify: changes to outline, turn, format and switch appear in the preview.

## 8. Export and final check

- [x] 8.1 Add the export: suggested name with date, cache file, copy to the target, progress, cancel, error message, removal of unfinished files, removal of old cache files at start. Verify: unit tests with a fake target for success, cancel, write error and old cache files; a device test reopens the file with `PdfRenderer` and checks page count and size.
- [ ] 8.2 (Skipped at archive time by the owner\'s decision.) Test on the owner's phone in flight mode with at least 10 real pages: magazine, book, warm light, a full-page photo. Verify: results and changed thresholds are noted in `docs/architecture.md`; paper looks neutral and even, and proportions match the printed pages.
- [x] 8.3 Update `README.md` (features, limits), `CLAUDE.md` (packages, device tests) and `docs/architecture.md`. Verify: the described commands run as written, and the gate, `assembleRelease` and `connectedDebugAndroidTest` pass.

## 9. Follow-up from the first real pages (`docs/test-plan.md`)

- [x] 9.1 Add a JVM test that runs `qpdf --check` and `pdfinfo` on a generated three-page file and is skipped when a tool is missing (check B1). Verify: runs and passes where the tools are installed; each tool call has a timeout.
- [x] 9.2 Let `RealPagesTest` write one result per line, also for two pages of one photo, plus render time and one PDF of all pages. Verify: ten lines from nine photos give ten images and a ten-page PDF that passes B2.
- [x] 9.3 Add a device test with a 12 megapixel photo and a rotated 50 megapixel photo that reports time and peak memory (check C2). Verify: passes on the emulator; the owner runs the same test on the phone for task 5.5.
- [x] 9.4 Stop bright areas of printed photos (sky, spray) from being taken for paper on the real pages, if a rule can be found that is not tuned to single pages; otherwise note the limit. Verify: unit tests with generated pages for each changed rule; D1 to D4 on the real pages; no page gets worse; `design.md` decision 7 and `docs/architecture.md` match the code.
- [x] 9.5 Walk through the app on the emulator (checks E1 to E3). Verify: results are noted in `docs/architecture.md`.
- [x] 9.6 Share one scan session between all instances of the activity. Found in the review and reproduced on the emulator: started by another app and then from the launcher, the app has two activities in one task, each with its own copy of the scan, and the older one overwrites the changes of the newer one. Verify: a test that fails without the change; the steps from the emulator no longer lose or break a page; a second activity does not delete the cache file of a running export.
