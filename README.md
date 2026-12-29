# PdfScan

Turns camera photos or imported scans of magazine and book pages into a clean, searchable PDF.

Status: first version. Tested on an emulator with generated pages and with real magazine pages, on which not all colour checks are met. Checks on a phone are still open.

## Features
- Take page photos with the camera inside the app, or with the phone's camera app, or add existing photos.
- A page can have up to 3 shots of the same page, taken with light from different sides. The app aligns them and replaces areas under glare with the print of another shot, only where it can verify that both lie on top of each other. Otherwise it uses one shot alone and says which.
- While the camera is open, one hint at a time says when the picture is blurred, glare is visible or the phone is tilted. A hint never blocks the shutter.
- The outline of a new page is suggested when a light page lies completely on a darker, plain surface; curved top and bottom edges are traced too.
- Correct the four corners, follow a curved page with the handle in the middle of the top and bottom edge (the page is flattened), split a double page into two pages, and turn pages in 90° steps. A strip of 0.4% at each side of the outline is left out, so that the table around the page does not show.
- Straighten to A4, A5, US Letter or a custom size (50 to 500 mm per side), one format per scan.
- Remove colour cast and uneven light by using the paper white; can be switched off per page.
- Reorder and delete pages. Scans survive an app restart.
- Keep several scans: a list to open, rename, delete and add them. "New scan" removes nothing. The name of a scan is suggested as the file name of its PDF. A running import, photo, export or AI reading stays with the scan it was started for.
- Export all pages as one PDF to a location you choose.
- "Retype text" per page, off by default: a white page on which the words that were recognised with certainty are set as sharp text in Noto Sans, and everything else (pictures, boxes, doubtful or unrecognised print) stays a cut-out of the page image. In the preview you can mark the retyped words, compare with the original, zoom up to 6x and tap a word to put its picture back. The export asks before it includes retyped pages, and the report names them. When the page changes, retyping is switched off until you check it again.
- The PDF can be searched and copied: the text is read on the device (Latin script, no key, no network) and placed invisibly over the page. If a page cannot be read, you are told and can export without text.
- Review report: per page the areas under glare and the words that are uncertain (under glare or recognised with low confidence), with their line. It can be shared as plain text.
- "Reduce glare" lowers mild sheen inside a glare area. It is off until you switch it on for a page. It fills nothing in.
- "Fill glare on plain background" per page, off by default: a washed-out spot on an even background, such as sky or a tinted area, away from all text, gets the colour of its surroundings. A spot with any structure, with anything darker in it or near text stays. The preview compares with the original, and the report lists each filled area as not coming from the photo.
- Optional "Read with AI" in the review report: difficult areas (uncertain lines and glare) are read by a model through OpenRouter with your own API key. You see how many areas are uploaded and agree before the first upload. Two readings, a decision rule, stronger models where they disagree; the PDF uses the result and the report lists what to check. Finished answers are stored and not paid for twice; a run sends at most 40 requests. Strict privacy demands providers without data retention and leaves Opus out.
- Runs on the device unless you start a reading, asks only for the camera, and only when you open it, in English and German. Needs Android 15 or newer.

## Limits
- Merging shots was tested on generated pages only, and its thresholds are untuned. It errs towards not combining: pages with little print, bent pages and pages next to a fold often end up with one shot. Shadows of the hand or phone in a further shot can be copied with a replaced area, and something that covers the page only inside the glare area of the first shot would be copied too. Glare that the detector misses is not replaced. Each further shot costs some seconds of rendering once per start of the app; this was not measured on a phone.
- The camera hints are untuned and see a reduced preview picture: a calm preview does not prove a sharp photo. Washed-out areas below clipping are not found. The camera takes one photo at a time, without flash, zoom or automatic shutter.
- Without the camera permission the camera app can be opened, but its photo does not come back to the app; add it with "Add photos". This is because Android refuses the camera app's answer to an app that declares the permission and does not hold it.
- If auto-rotate is locked, a page photographed sideways has to be turned by hand.
- The camera was not tried on a phone.
- The suggested outline was tested on generated pictures only, not on real photos. No suggestion is made for dark pages, busy or colourful surfaces, a page that covers less than half of the photo or reaches its edge, a page with a dark or coloured part at its border (also a spread with a photo on one side) or curved left and right edges; then set the outline by hand. A plain double page is suggested as one outline. A large light box on a dull, dark page that fills the photo can still be taken for the page, and a part of a page in the colour of the surface is cut off.
- Curves are flattened from the top and bottom edge only; text lines are not analysed.
- Glare detection was tested on generated pictures only and its thresholds are untuned. Bright printed areas, such as white boxes on tinted paper, can be listed as glare. "Reduce glare" leaves sharply bounded areas and areas without raised print alone, but can still darken a printed area that looks like sheen; check the result. It does little on paper near white, where it fades out before clipping. Washed-out areas that are not brighter than the paper are missed; on very bright paper the report says that glare could not be judged. Destroyed areas stay as they are.
- Filling was tested on generated pages only and its thresholds are untuned. It leaves most spots on grainy photos, at sharp or wide glare and near text; on white corrected paper there is little to fill. It cannot know what a spot hides completely: something that was printed there, or a smooth white glow that is part of the picture, would be covered. Compare with the original.
- The report cannot list words that were not recognised at all, only the glare area over them. Words cannot be edited.
- Retyped text can be wrong: a word that was misread with high confidence and about the same width is visible. Compare it with the original. All retyped text is Noto Sans Regular; bold, italic and the typeface are lost.
- Retyping was tested on generated pages only, not on a device, and its limits are untuned. It errs towards keeping pictures, so real pages, especially with serif type or grain in the paper, may keep many words or patches as picture. Print nearly as light as the paper that was not recognised (above about 91 % brightness) or very bright, colourless parts of pictures at their edge can still be painted white. A lost sign that touches a letter of a retyped word can go unnoticed.
- Reading with a model was tested against a fake service only: real cost, accuracy, whether the privacy settings still route to each model and whether the model names are right are unverified. Cancelling or a lost connection can still cost the request that was on its way, and that area is asked again on the next run. It stops when the app process is stopped. At most 12 areas and 60 % of a page are uploaded; the rest is listed. A refusal or an answer that the recognition hardly confirms is not used; a remark that the app does not recognise as one can still get into the text. Where the model reads lines that were not recognised, their place on the page is a guess. Where glare covers a picture, a model may answer with text that is not on the page; it is listed with the glare words, so check the report.
- Recognised text cannot be checked or edited, and can hold errors. Only Latin script is read. Text that does not run horizontally on the page is placed poorly.
- The bundled recognition model makes the release APK about 36 MB (all three ABIs; 32-bit x86 is not supported).
- Scans keep their photos until you delete them, so the app's storage grows; the list shows no sizes. No search, folders or moving pages between scans. No PDF import.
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

`connectedDebugAndroidTest` uninstalls the app afterwards, which deletes all scans on that device.

## Privacy
Pages are processed on the device. The camera permission is used only for the camera screen; no location is written into a photo. The app has the internet permission for one purpose: reading difficult areas, which needs your OpenRouter key, your consent and your start. Then cut-outs of those areas (never a whole page) go to OpenRouter and the model provider, with `data_collection: deny`. "Test key" sends the key only. The key is encrypted with the Android Keystore and excluded from backup. ML Kit's usage reporting is removed from the manifest, so it cannot send anything either; a test checks this. Third-party notices are in [NOTICE](NOTICE).

## Docs
- [Architecture](docs/architecture.md)
- [Test plan](docs/test-plan.md)
- [Roadmap and open decisions](docs/roadmap.md)
- [Research](docs/research.md)
- [Findings from the manual restoration](docs/scan-restoration-brief.md)
