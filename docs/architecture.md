# Architecture

Status: built in OpenSpec change `capture-to-pdf`, archived in `openspec/changes/archive/`; real pages were rendered on an emulator, the colour checks D1 to D4 are not all met, and checks on a phone were skipped when the change was archived. The reasons are in that change's `design.md`. The changes `searchable-pdf`, `page-shape`, `glare-report` and `llm-reading` were archived there too, without a test on a phone, on real pages or against the real OpenRouter service.

## Layout

One Gradle module, `:app`. Packages below `de.majuwa.android.pdfscan`:

| Package | Task | Android imports |
|---|---|---|
| `imaging` | outline with curved edges, edge detection, page formats, mapping, resampling, paper white, glare mask and sheen reduction, rules of the camera hints, alignment and merge of several shots | no |
| `text` | recognised words and their places on the page, stored readings, report model and text | no |
| `pdf` | streaming PDF writer with invisible text layer and visible retyped text, the font of that text and its subsets | no |
| `rebuild` | which words of a page may be retyped, and what stays of its picture | no |
| `fill` | which glare spots on plain background may be covered, and with what | no |
| `llm` | reading difficult areas with a model: transport, OpenRouter client, areas, crops, decision rule, run | no |
| `settings` | model settings; API key encrypted with the Android Keystore | only the Keystore and preferences files |
| `draft` | scans: pages, settings, storage, every change to one scan (`ScanSession`) and the list of scans (`ScanLibrary`) | no |
| `camera` | CameraX session, reading of the preview frames, tilt sensor | yes |
| `render` | decode photo, render page, encode JPEG, recognise text, export | yes |
| `ui` | theme, page list, page editor, review report, `ViewModel` | yes |

`MainActivity` owns the calls to other apps (camera app, photo picker, file dialog, share sheet, app settings) and the request for the camera permission.

`imaging`, `pdf`, `draft` and `text` do not depend on other packages (`draft` also uses the version of `rebuild`, which uses `imaging`, `pdf`, `text` and `llm`), except that `draft` uses the value types from `imaging`, `text` and `llm`, `fill` uses `imaging` and `text`, `pdf` those from `text`, `llm` those from `text` and `imaging`, and the report in `text` the result type of `llm`. `PdfExporter`, `ReportBuilder` and `OcrSlot` in `render` have no Android imports either. They are tested with plain JVM tests. A separate module is worth it only when a second app or a command line tool needs this code.

## Pipeline

```text
camera of the app / camera app / photo picker
  -> photo file in private storage (never changed)  + settings (outline, turn, correction)
     (the outline of a new page is suggested from the photo reduced to 800 pixels)
  -> inner outline: 0.4% trimmed per side (stored corners unchanged)
  -> decode only the outline's region, sRGB, at most 24 MP
     (orientation is applied to coordinates, not pixels)
  -> PageMap: output page -> photo          (homography; Coons patch with curved edges)
  -> resample in bands to the page format   (at most 300 dpi and 12 MP, no upscaling)
  -> with further shots: align each with the first one and put its pixels over verified glare areas
  -> glare mask from a small uncorrected rendering; if switched on, sheen lowered inside it
  -> paper white: curved / plane / uniform / none
  -> if filling is on: plain glare spots away from text covered with the surrounding colour
  -> if retyping is on: blank paper and retyped words painted white
  -> JPEG
  -> text recognition on the same pixels (ML Kit, export only)
  -> PDF writer: image + invisible words -> file chosen by the user
```

Preview and export use the same renderer at different sizes. The paper white always comes from its own small rendering, so both get the same colours.

## Rules

- Transparent parts of a picture are shown white.
- Flat mid-tone areas behind a brightness step are not paper, and only tiles that follow the fit set the range of the correction.
- The original photo is the only source. Results are always rendered again from it.
- Outline points are fractions (0..1) of the upright photo.
- One page is rendered at a time, to limit memory. Waiting for the turn has a time limit.
- No `ImageDecoder` for photos: it allocates a second full bitmap when it scales, crops or rotates.
- Photo files are cleaned up only after the draft was loaded successfully. An unreadable draft is never overwritten or cleaned up; only deleting that scan removes it.
- The app declares `CAMERA` for its own camera, with both camera features optional. It is asked for only when the user opens the camera. While it is declared and not granted, `ACTION_IMAGE_CAPTURE` throws `SecurityException`, so the camera app can then only be opened, not asked for a photo.

## Page geometry

- A `Quad` has four corners and, per edge, optional points between them. A curve is interpolated with PCHIP over the offset from the straight line between the corners, so moving a corner keeps its shape.
- `CoonsMap` builds the patch in the plane of the corners, with each edge parametrised by arc length, and then applies the homography. With straight edges it equals the homography, and `Homography` is used directly. The page proportions come from the arc lengths in the photo; the decoded region covers a grid of the whole patch; the 0.4% trim is taken in page coordinates.
- A valid curve has its points in order, at most a quarter of the edge length from the straight line, and gives a patch without folds inside the photo. The test is the same for every turn. A stored outline that fails it is replaced by the default one; the rest of the scan is loaded.
- `EdgeDetector` separates the page from the colour of the photo's border (Otsu), takes the outermost points of the largest region as corners and follows the border between them. It returns nothing unless the page is clearly brighter than a surface of little colour, covers 50 to 95% of the photo, has nothing next to it that differs from the surface (a part that would be cut off), and at least 90% of each edge fits a straight line (left, right) or a curve (top, bottom).
- A new page is stored with the default outline first. The suggestion replaces only that one, so it never changes an outline that the user set. It does not wait for the render gate and is given up after 10 s.
- A page has its own `id`, because the two halves of a split page share a photo file. The file is deleted when no page uses it.
- Draft version 2 added ids and curve points, version 3 further shots, version 4 the name and creation time of the scan, version 5 the approval to retype a page, version 6 the switch to fill the background. Older versions are read as they are; the page ids of version 1 are the photo names.

## Camera

- `CameraSession` binds preview, photo and frame analysis to the lifecycle of the activity (this combination of streams is guaranteed on every camera level; without it the analysis is left out). The back camera is used, else the front one. It unbinds only its own use cases.
- Photos: highest 4:3 resolution of the normal mode, JPEG 95, no flash, no location. The rotation of the display at the moment of the shutter goes into EXIF, which `PhotoDecoder` applies. The preview shows the whole 4:3 picture.
- A photo goes through the same `prepareCapture` / `captureFinished` of `ScanSession` as one of the camera app. `CameraRun` refuses a second shutter press until the photo is stored or has failed, gives up after 30 s, and keeps the photo when the screen was left. A file that CameraX finishes after that is removed at the next load.
- Hints: at most every 250 ms the brightness plane of a frame (about 1280 x 960) is checked by `FrameCheck` in the middle 80 %. Glare is a clipped spot in unclipped surroundings; blur is a small share of an edge falling into one pixel. Tilt comes from the gravity sensor, 12 to 50 degrees. `HintFilter` shows one hint, blur before glare before tilt, after two checks that agree. All limits are in `FrameThresholds` and untuned.

## Several shots

- A page has up to 3 shots: `Page.photo` and `Page.shots`, each further one with an optional outline. Added in draft version 3; older versions are read as they are. The render key names the shots and `MERGE_VERSION` only when there are any, so keys and paid readings of other pages stay valid.
- A map leads from the page into each further photo: the outline of that shot (else of the first one), a homography, and a 9 x 12 grid of small offsets. `ShotAligner` finds it with block matching (zero-mean normalised cross-correlation, RANSAC with a fixed seed) on pictures of 256 to 2048 pixels and rates the shot not matched, rough or exact.
- `MergePlanner` decides per glare area and tile of the glare mask. Pixels of another shot need: that shot exact and clean there, verified print nearby, the same print in place on the seam, a light difference that a smooth gain explains, and a darker result (glare only adds light). `ShotBlend` mixes over about 1 mm.
- When nothing is replaced, one shot is used for the whole page: the first, or another of the same page that holds all of it with at most half the glare. A shot that is not matched is never used.
- When a shot does not match, further start places are tried (the outline of the first shot, quarter turns). Further shots that meet in one area are compared with each other. `PageRenderer` renders the first shot, decodes of each further photo only the part under its tiles, and then corrects the merged picture: at most one decoded photo and one output bitmap at a time. The alignment holds greyscale pictures of about 20 MB. The last 32 plans are kept in memory, so that thumbnail, preview and export agree.
- All limits are in `MergeThresholds` and untuned.

## Text layer

- `OcrEngine.read` takes the rendered bitmap over. An ML Kit task cannot be cancelled, so `OcrSlot` keeps the slot and the bitmap until the task's completion listener runs, also after a timeout (60 s) or a cancel. No further recognition starts before that. Before rendering a page, an export with text waits for it and fails when it does not end; an export without text waits at most 5 s and then continues.
- Recognition runs outside the render gate, so previews are not blocked by it.
- A render waits 60 s for its turn. The export and thumbnails wait up to ten times as long by asking again (`retryWhenBusy`).
- The page is encoded as JPEG before recognition starts, because recognition ends with the bitmap recycled. Both see the same uncompressed pixels.
- A failure is a `RecognitionException` with the page number; no file is written. The user may export again without text and chooses the location again, because the empty document of the failed export is deleted.
- The PDF has one Type0 font per file (`Identity-H`, CIDFontType2), written only when a page has words. It embeds the glyphless font of Tesseract (`NOTICE`); every CID shows its one empty glyph, half as wide as the text size. Words are drawn with render mode 3. All words of a line share one size and baseline (the medians of their box heights and bottoms), so that readers keep them in one line; each word has its own `x` and `Tz` so that it spans its box in width. Characters outside the BMP and control characters are dropped.
- The manifest removes `ACCESS_NETWORK_STATE` and the `datatransport` services and receiver that ML Kit brings. Without the backend service its reporting has no destination, which matters because the app has `INTERNET` for reading with a model.

## Retyped pages

- Retyping is an approval of what the user saw: `Page.rebuild` holds a key of the render key, `OCR_VERSION`, `GLARE_VERSION` and `REBUILD_VERSION`, and counts only while it fits. It is not part of the render key, so readings and paid model answers stay valid. `keep` holds the boxes of words that the user put back; a change of outline, turn, format or shots forgets them. A reading with a model that doubts fewer words than the one before withdraws the approval.
- `PageFinisher` is used by preview and export. It gets the reading (made if needed), renders the page again at full size, lets `RebuildPlanner` decide, and paints in bands. Planning and painting run outside the render gate.
- The rule is that nothing disappears that was not retyped with certainty or is blank paper. A word is retyped only when it was read with a confidence of 0.8, no model doubts, moved or added it, the font has its characters, it has a letter or digit, no glare lies on it, there is clean paper around it, its ink has no more marks and small marks than its text explains (and the dots of its umlauts), no long run of ink, no faint print beside the ink, and its width, height and baseline fit the font. Marks that stand alone high or low must be explained by characters that stand there. Sizes and baselines come from the recognition alone, and the tiles of every recognised word that is not set are kept.
- A tile of 2 mm is blank only without any darker or coloured pixel. Tiles under glare, neighbours of kept tiles, blank areas that do not reach the page border and the rectangles of pictures stay; words that touch a picture are given back.
- The PDF holds one JPEG and both fonts: retyped words filled in Noto Sans (subset, glyph numbers as codes), all other words invisible as before. A file without retyped pages is written as before. The screen draws the same font without kerning and ligatures.
- All limits are in `RebuildThresholds` and untuned.

## Filled background

- `Page.fillBackground` is applied after rendering and is not part of the render key. Recognition, glare detection and crops for a model see the unfilled page.
- `PageFinisher` measures the spots on the very bitmap that it fills, for preview and export alike; no stored patch is applied. The reading stores only the areas (`PageReading.fill`), measured the same way, for the report.
- A spot is filled only when it is small, washed out, holds nothing darker than its surroundings and no step or bend that added light would not make, the surroundings follow one plane of colour, and it is away from all words and text blocks of the recognition and of a model. The fill is that plane plus grain. All limits are in `FillThresholds`, untuned.

## Glare

- `GlareDetector` works on tiles of the uncorrected analysis rendering (long edge 1024). The paper reference is a robust plane through the largest surface in a paper colour: connected flat tiles without a step in brightness or tint. It does not use the colour fit, whose paper a large spot can become. A tile counts when it is clearly brighter than the reference and low in contrast; when it holds ink and its dark floor (against a plane through the page's ink) and brightness are both raised; or when it is mostly near clipping while the paper is not. Without paper only clipping counts, and only when the surroundings are not clipped. Small groups are dropped, small gaps closed. An area is stored as its bounding box (position in the report) and as runs of tiles per row (test of words). On paper brighter than 0.93 the mask is marked as not judged.
- `SheenReduction` runs only when the page's "reduce glare" is on. It changes a mask area only with a soft border and at least two ink tiles with a floor raised against the print around it. It subtracts what floor and brightness lie above the surroundings, at most 0.25; a tile without ink at most what the ink tiles show. It runs before the paper white, falls to zero towards the mask border, fades out from 215 to 250 of the brightest channel and never goes below the clean floor.
- All thresholds are in `GlareThresholds` and untuned.

## Readings and report

- A `PageReading` holds the recognised text (with the number of the OCR block of each line) and the glare areas of one rendering. Its render key names photo, outline, turns, correction, glare reduction, format and `RENDERER_VERSION`; text and glare have their own versions (`OCR_VERSION`, `GLARE_VERSION`). A change to glare detection or sheen reduction also raises `RENDERER_VERSION`, because it changes the pixels.
- Readings are stored as `reading-<pageId>.json` next to the draft, written only through `ScanSession`, and only while the page exists with that key. They are deleted with their page; a damaged one is ignored.
- `ReportBuilder` reads only pages without a current reading; a recognition that fails keeps the stored text. A word is uncertain when its box overlaps a tile under glare or its confidence is below 0.6. The export uses the stored text of a matching reading and recognises the other pages; it does not store readings itself.

## Reading with a model

- `chooseRegions` picks uncertain OCR lines (merged within their block, at most 12 lines) across the width of the block, and glare without words. At most 12 areas and 60 % of a page; glare first.
- The plan of a page (`ModelPage`: render key, recognised text it was made from, areas, answers) is stored as `model-<pageId>.json`, written only through `ScanSession` while the page still has that key. It is made once per rendering, so nothing is asked twice. A run names the render keys that it counted and sends nothing for a page that changed. The corrected text is computed from it (`corrected()`), by the report and the export alike. An answered plan that a new rendering replaces is kept as `model-<pageId>.<hash of the key>.json` and counts again when the page is as it was; both go with the page.
- `crops` renders without colour correction and sheen reduction, cuts all areas, releases the bitmap, then blanks, scales and encodes (colour and CLAHE grey). No gate or bitmap is held during requests.
- `ReadingJob` asks one request at a time, at most 40 per run. `OpenRouter` stores a received answer also when the caller is cancelled. Retries: 408, 429, 503, 529, three times, `Retry-After` up to 60 s. Never after a failure once the body was sent, 502 or 524. A truncated answer is asked for once more.
- `decide` aligns the two readings with each other and with the OCR words. Answers that the recognition does not confirm, and refusals, are unusable. At the edges only chatter is dropped; lines that OCR missed are placed in the hidden glare parts. A word is settled by a stronger model only when it agrees with an earlier unmarked reading.
- `ReadingRun` is one per process (`SharedScan`), with its own scope. Its state names the scan that it reads (`ReadingTarget`), so another scan shows that one is being read and cannot start. It ends with the process.
- The key is never in a saved instance state, an exception message or a `toString`. `UrlTransport` follows no redirects and uses fixed-length streaming, so the platform does not send a POST twice.

## App

- Five screens: page list, list of scans, camera, page editor (outline and result) and review report. The current screen is state in `ScanViewModel`.
- A change to the scan becomes visible only after it was stored. Photo files are deleted only after that.
- A second activity can exist, started by another app and then by the launcher. All activities of the process share one `ScanSession` per scan, which loads that scan once; old cache files of exports are cleared once. `launchMode` is not used: it would close the camera or picker above the activity, or not cover the case.
- One capture at a time: `ScanSession` refuses a second one until the result came back, and each capture gets a new file name. When the `ViewModel` that opened the camera is cleared, the capture can be replaced; its result, if it still arrives, adds its page. The activity keeps the file name in its saved state for that. A capture that was pending at the start of the process counts the same way. Known limit: while another activity waits for the camera, "Take photo" does nothing and shows no message.
- The activity result callbacks are registered with the activity, so that results arrive after the app was stopped. `ScanSession` makes them wait for the stored scan.
- The photo folders `files/scan` and `files/scans` are shared with the camera app through a `FileProvider`, one file at a time.
- The result view of a page holds the switches, the zoom and the words of the retyped page; thumbnails always show the page image.
- The outline view shows the photo turned by the page's quarter turns. The stored outline always refers to the upright photo.
- Export writes to the cache, then copies to the chosen document. After a failure the document is deleted, except when it already had content and was not opened yet.

## Several scans

- `ScanLibrary` keeps one `ScanSession` per scan id for the life of the process. A session is never replaced and an id is never used again, so whatever holds a session stays with its scan.
- New scans are in `files/scans/scan-<UUID>/`. The scan from before the list stays in `files/scan` with the id `scan`; nothing is moved. `files/scans/open` names the scan opened last.
- Only `DraftStore.create` makes a folder. A delete moves the folder to `files/scans/.trash-<UUID>` in one step, then removes it, and the next start removes what is left. The session is `Deleted` afterwards: late imports, photos, readings and answers store nothing and cannot bring the folder back.
- Listing reads drafts without cleaning up; only loading a scan removes unused files, as before.
- Each activity has its own open scan (`LibraryRun`). The camera app, the photo picker and the file dialog save the id of the scan that they were opened for, so their results find it after a restart; without a saved id it is `scan`.

## Decoding findings

- HEIF: on the API 35 emulator the decoder does not apply the rotation stored in the HEIF container, so the EXIF mapping applies to HEIC as to JPEG. A HEIC that has only the container rotation and an EXIF orientation of 1 (made by patching the test file) is therefore shown as stored; the user can turn it. Decoders on real phones are not checked yet.
- Only formats that `BitmapRegionDecoder` reads are accepted. Others, such as GIF and BMP, count as unreadable.
- Page images are stored as JPEG with quality 85.

## Device tests

CI runs them on API 35 and API 37 emulators, where the tests that need real pages are skipped, and the camera test where the emulator has no camera. With an API 35 emulator or a phone connected: `./gradlew connectedDebugAndroidTest`.

### Real pages

`RealPagesTest` renders your own photos for a visual check and is skipped without them. Keep the photos in `testdata/real-pages/` (ignored by git), together with `pages.txt`, one line per page:

```text
# file  x1 y1 x2 y2 x3 y3 x4 y4  [turns]  [a4|a5|letter|WIDTHxHEIGHT]
page1.jpg 310 250 2780 300 2900 3800 200 3750 0 a4
```

The corners are pixels of the upright photo, clockwise from the top left of the page.

`connectedDebugAndroidTest` uninstalls the app afterwards, which deletes these files, so run the test by hand. The first run creates the input folder; the app cannot read a folder that `adb` created.

```sh
APP=de.majuwa.android.pdfscan
DIR=/sdcard/Android/data/$APP/files
TEST="-e class $APP.render.RealPagesTest $APP.test/androidx.test.runner.AndroidJUnitRunner"
./gradlew installDebug installDebugAndroidTest
eval "adb shell am instrument -w $TEST"
adb push testdata/real-pages/. $DIR/real-pages/
eval "adb shell am instrument -w $TEST"
adb pull $DIR/real-pages-results testdata/
```

The results are one JPEG per line, named after the line and the photo (`01-page1.jpg`), so that two pages of one photo stay apart, `all.pdf` with all pages, written by the app's exporter, and `report.txt` with the correction model, the paper colour and the render time of each page. Results of an earlier run are removed first. Check the PDF with `qpdf --check` and `pdfinfo`.

## Findings on the first real pages

Ten pages from nine photos of one magazine in one light, reduced to 3.7 megapixels, rendered on an API 35 emulator. Not yet checked: other paper and light, full resolution, a phone. Checks D1 to D4 are those of `docs/test-plan.md`, measured at five to seven hand-picked places of blank paper on six pages and in hand-picked rectangles of the printed photos.

- D4 (pages without paper unchanged) holds on two of four such pages: the dark full-page photos get no correction. The two bright full-page photos are changed visibly.
- On the page with a large dark photo above text the photo stays as it was.
- D1 (channels at most 0.03 apart) holds at every measured place on one of the six pages; the largest difference on a page is 0.01 to 0.05.
- D2 (paper 0.90 to 1.0) holds at every place on two of the six pages, and on three without the two places that are a tenth of the page width from the fold (0.79 and 0.62), which D2 excludes. The other misses are 0.76 to 0.89.
- D3 (at most 2 percentage points more clipped pixels) fails on six pages: a full-page photo with sky and spray (+12), another photo page without blank paper (+8), two pages with sky in the upper half (+15 and +12), a text page with photos (+5), and a white page with tinted boxes (up to +42 in one bright photo).
- A full-page photo with sky and spray and no blank paper gets the curved model with a paper value from 0.40 to 1.05, so that one corner is washed out.
- The white page with tinted boxes falls back to one uniform correction, so that the light falloff stays (paper 0.76 to 1.0).

No rule was found that keeps sky and spray apart from paper without harm elsewhere, so the algorithm is unchanged. In these photos the flat bright areas of printed photos and the paper overlap in brightness (paper 0.45 to 1.0), colour (red/green and blue/green within about 0.1 of each other) and flatness. Tried on these pages:

| Change | Effect |
|---|---|
| Colour limit 0.06 instead of 0.12 | D3 on the pages with sky in the upper half hardly changes; one photo page without paper gets better (+12 to +7), another worse (+8 to +14) |
| Flatness limit 0.025 instead of 0.04 | two photo pages are left nearly or fully alone, but a photo on a text page clips more (+0.1 to +11.8) and a dark page without paper is brightened (+56); paper is about as neutral (31 instead of 30 of 36 places within the limit, mixed by page) |
| No extra allowance for distance from the paper | no effect |
| Only the region the paper starts from, no separate regions | the photo pages without paper are left alone, but paper on a page with sky in the upper half is lost (difference between channels up to 0.18) |
| Largest region as the start, no separate regions | a dark page without paper is brightened (+56) |
| Fit that leans towards the brightest tiles | paper more neutral, but darker than 0.90 in more places, and the photo with spray gets worse |
| No correction for curved and plane when more than 5% of the tiles are not paper and over 5% brighter than the fitted paper | the page with spray stays as it was (+12 to 0), the other nine are unchanged; not robust against glare, see below |

The last rule was not taken over. With a synthetic glare spot added to every page, in four different places, a page with sky in the upper half lost its correction in one case, and the page with spray was corrected again in two.

The model can also depend on how exactly the corners are set. With each corner of a full-page photo moved at random by up to 2% of the photo size, the model was uniform, plane or curved, and differed from the one of the given corners in 4 of 7 trials; on the page with spray it changed from curved to plane in 2 of 7.

The user can switch the correction off for such a page. A better answer probably needs to know where the printed pictures are.

## Walkthrough on the emulator

Checks E1 to E3 of `docs/test-plan.md`, API 35 emulator with a software CPU, three real pages, driven with `adb`.

- E1: import in the chosen order, all four corners dragged, turn and correction switch: the preview followed each change. While a new preview is made, the old picture and its text stay, without a sign of progress. On this emulator that took up to a minute.
- E2: a page was moved and another deleted, together with its photo; the scan was the same after `am kill` and a restart.
- E3: the PDF had both pages in the right order and orientation and passed `qpdf --check`. The first export, started while the page list still made its thumbnails after the restart, ended without a file about 60 s after its start. This fits the 60 s limit for waiting on the renderer; the message was not seen. The second one, without other work, passed. A phone is not expected to reach the limit, but the export depends on it.

Not covered: the camera app, German texts, dark mode and TalkBack.

Two activities, after the scan session was shared (same emulator): a page deleted in the second, a page moved in the first and a photo imported in the second all showed in the other activity, and after a restart the scan listed exactly the photos on disk. Some thumbnails showed "No preview" while the renderer was slow, also after the restart with one activity. The likely cause is the 60 s limit for waiting on the renderer; this was not confirmed. Later fixes to the handling of captures and imports were tested on the JVM only.

## Planned extension points

| Feature | Where |
|---|---|
| Text-line or neural dewarping | another `PageMap` |
| PDF import | another source of photo files |
| Sign-in with PKCE | `settings` |
| Background reading | `ReadingRun`, stored model pages |
