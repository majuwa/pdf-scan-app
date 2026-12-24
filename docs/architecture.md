# Architecture

Status: built in OpenSpec change `capture-to-pdf`; checks with real pages and on a real phone are still open. The reasons are in that change's `design.md`.

## Layout

One Gradle module, `:app`. Packages below `de.majuwa.android.pdfscan`:

| Package | Task | Android imports |
|---|---|---|
| `imaging` | outline, page formats, mapping, resampling, paper white | no |
| `pdf` | streaming PDF writer | no |
| `draft` | current scan: pages, settings, storage, and every change to it (`ScanSession`) | no |
| `render` | decode photo, render page, encode JPEG, export | yes |
| `ui` | theme, page list, page editor, `ViewModel` | yes |

`MainActivity` owns the calls to other apps: camera, photo picker and file dialog.

`imaging`, `pdf` and `draft` do not depend on other packages, except that `draft` uses the value types from `imaging`. `PdfExporter` in `render` has no Android imports and is tested on the JVM too. They are tested with plain JVM tests. A separate module is worth it only when a second app or a command line tool needs this code.

## Pipeline

```text
camera app / photo picker
  -> photo file in private storage (never changed)  + settings (outline, turn, correction)
  -> inner outline: 0.4% trimmed per side (stored corners unchanged)
  -> decode only the outline's region, sRGB, at most 24 MP
     (orientation is applied to coordinates, not pixels)
  -> PageMap: output page -> photo          (4 corners now, curved later)
  -> resample in bands to the page format   (at most 300 dpi and 12 MP, no upscaling)
  -> paper white: curved / plane / uniform / none
  -> JPEG -> PDF writer -> file chosen by the user
```

Preview and export use the same renderer at different sizes. The paper white always comes from its own small rendering, so both get the same colours.

## Rules

- Transparent parts of a picture are shown white.
- Flat mid-tone areas behind a brightness step are not paper, and only tiles that follow the fit set the range of the correction.
- The original photo is the only source. Results are always rendered again from it.
- Outline points are fractions (0..1) of the upright photo.
- One page is rendered at a time, to limit memory. Waiting for the turn has a time limit.
- No `ImageDecoder` for photos: it allocates a second full bitmap when it scales, crops or rotates.
- Photo files are cleaned up only after the draft was loaded successfully. An unreadable draft is never overwritten or cleaned up until the user confirms a new scan.
- The app does not declare the `CAMERA` permission. Otherwise the camera intent fails until it is granted.

## App

- Two screens, page list and page editor (outline and result). The current screen is state in `ScanViewModel`.
- A change to the scan becomes visible only after it was stored. Photo files are deleted only after that.
- One capture at a time: `ScanSession` refuses a second one until the result came back, and each capture gets a new file name.
- The activity result callbacks are registered with the activity, so that results arrive after the app was stopped. `ScanSession` makes them wait for the stored scan.
- The photo folder `files/scan` is shared with the camera app through a `FileProvider`, one file at a time.
- The outline view shows the photo turned by the page's quarter turns. The stored outline always refers to the upright photo.
- Export writes to the cache, then copies to the chosen document. After a failure the document is deleted, except when it already had content and was not opened yet.

## Decoding findings

- HEIF: on the API 35 emulator the decoder does not apply the rotation stored in the HEIF container, so the EXIF mapping applies to HEIC as to JPEG. A HEIC that has only the container rotation and an EXIF orientation of 1 (made by patching the test file) is therefore shown as stored; the user can turn it. Decoders on real phones are not checked yet.
- Only formats that `BitmapRegionDecoder` reads are accepted. Others, such as GIF and BMP, count as unreadable.
- Page images are stored as JPEG with quality 85.

## Device tests

Not run in CI. With an API 35 emulator or a phone connected: `./gradlew connectedDebugAndroidTest`.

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

The results are one JPEG per page and `report.txt` with the correction model and the paper colour.

## Planned extension points

| Feature | Where |
|---|---|
| Edge detection | sets the outline |
| Dewarping | another `PageMap` |
| PDF import | another source of photo files |
| Glare mask | original photo plus the same `PageMap` |
| OCR | reads the rendered page, adds invisible text in the PDF writer |
| OpenRouter | crops of rendered pages; the app must work without a key |
