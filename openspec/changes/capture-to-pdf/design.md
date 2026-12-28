# Design

## Context

See `proposal.md` for the motivation. The code base is a skeleton: one `:app` module, one activity, Compose Material 3, minSdk 35, all warnings are errors. The findings in `docs/scan-restoration-brief.md` come from eight pages, so every threshold below is a starting value. `docs/research.md` recommends OpenCV and CameraX for the full product. This change checks what the first slice really needs.

## Goals / Non-Goals

**Goals:**
- Image processing, PDF writing and draft storage run in plain JVM unit tests, without a device.
- Edits never touch the original photo.
- Later changes can add curved pages, PDF import, glare masks and a text layer without rewriting this one.

**Non-Goals:**
- Placeholder interfaces for later features. Only the seams listed in decision 9 exist, and each one is used now.
- Processing while the app is in the background.

## Decisions

### 1. Photos plus settings, rendered on demand
A page is the untouched photo file plus its settings: outline, quarter turns, correction on or off. Previews and the PDF are always rendered from the photo.
- Why: edits are lossless, and later steps need original pixels. Glare masks must be computed before colour correction.
- Alternative: store the corrected image. Rejected, because each edit would lose quality and old pages could not profit from later improvements.

### 2. System camera app instead of CameraX
Capture uses `ActivityResultContracts.TakePicture` with a `FileProvider` URI that points into the app's private storage. `FileProvider` is part of `androidx.core`, which is already a dependency.
- Why: full resolution and the vendor's own processing, no camera UI to build, no permission. The manifest must **not** declare `CAMERA`: Android throws a `SecurityException` for this intent when the permission is declared but not granted.
- Alternative: CameraX 1.7. It is needed for live hints, locked exposure and several shots of one page. It comes with those changes and will replace only this entry point.
- Cost: one round trip to the camera app per page.
- The name of the pending photo is on disk before the camera opens. After process death the result can arrive before the draft is loaded, so the callback waits for the load and then matches it.
- "Success" from the camera app is not trusted: the file counts as a page only if its header can be decoded. An empty or broken file is deleted and reported.
- Only one capture can be open in a process, and each gets a new file name, so a double tap cannot overwrite a stored page. After process death, or when the `ViewModel` that opened the camera is cleared, a new capture replaces the pending one. Cleared does not mean that no result comes: with a recreated activity it still does. The activity therefore keeps the file name in its saved state, and a result adds the file it was asked for, also after it was replaced, as long as the process that replaced it lives; after another process death the replaced file is gone.
- A missing camera app shows up as `ActivityNotFoundException` at launch. It is caught, the pending name is cleared, and a message is shown.

### 3. System photo picker, copy at once
Import uses `PickMultipleVisualMedia` with images only and ordered selection. Each photo is copied to private storage right away, because the read access is temporary. The original bytes are copied, not a re-encoded image. A copy counts as a page only after its header was decoded successfully.

### 4. Pure Kotlin image processing, no OpenCV yet
The slice needs a four-point transform, a bilinear sampler, percentiles and a small least-squares fit. That is a few hundred lines on an `IntArray`.
- Why: it runs in JVM tests, and it saves about 12 MB of compressed native code (arm64).
- Alternative: OpenCV. It pays off for edge detection, UVDoc and glare work. The change that first needs it adds it.
- Alternative: `Matrix.setPolyToPoly` with `Canvas`. Short, but it needs a device to test and cannot follow a curved map later.

### 5. One mapping interface for geometry
```kotlin
/** Maps a point of the output page (0..1) to a point in the upright photo (0..1). */
fun interface PageMap { fun map(u: Double, v: Double, out: DoubleArray) }
```
A homography implements it now. A Coons patch or a model grid can implement it later, with the same resampler. Outline points are stored as fractions of the upright photo, so they do not depend on the decode size. A quarter turn only changes which outline corner is the top left one; no pixels are rotated separately.

A corner set by hand is rarely exact, and a corner just outside the page leaves a dark sliver of the table along an edge. The renderer therefore maps the points (t, t) to (1-t, 1-t), with t = 0.004, through the outline's homography and uses these four points as the outline. Page size, paper analysis, preview and export all use this inner outline; the stored corners do not change. Four points fix a homography, so the inner one is the outer one limited to that range: nothing is distorted and the proportions stay. The page size is computed from the inner outline, so the photo is still never enlarged. The outline view shows the photo and the stored corners without the trim.
- Alternative: enlarge the margin only where a dark sliver is detected. Rejected for now, because it needs edge detection.
- Cost: about 1 mm of an A4 page is lost at each side.

### 6. Page format and output size
The format belongs to the scan, the orientation to the page. Orientation compares the mean lengths of opposite outline edges in photo pixels after the turn.

Output resolution: for each axis, divide the longer of its two outline edges (in photo pixels) by the page side in inches. Use the **lower** of the two values, at most 300 dpi, for both axes. A squeezed page (the brief found about 12%) is then never enlarged on either axis; it loses a little detail on the denser one. A page image has at most 12 megapixels. A4 at 300 dpi needs 8.7, so only larger custom sizes get fewer dpi.

The renderer takes the format as a parameter per page. A later per-page format can be added to the draft as an optional field with a default, which old files can be read without. The unused field is not added now.

### 7. Automatic paper white
The field is estimated on its own small rendering of the page, 1024 px on the long edge, with its own decode. That decode depends only on the photo, outline, turn and format, never on the size of the preview or export. Both therefore get the same model and the same field. The field is a function of page coordinates and can be evaluated at any size. Values are sRGB-encoded, as in the manual restoration.

1. Split into 14 px tiles. Per tile, take the 75th percentile per channel. Sparse text does not affect it.
2. A tile is a paper candidate if it is
   - not dark: luma at least 0.3;
   - bright for its surroundings: at least 0.85 of the 90th percentile among neighbouring tiles;
   - flat on the bright side: the 90th and 50th luma percentiles are at most 0.04 apart (photos vary in both directions, text only towards dark);
   - similar in colour to the median of the brightest quarter of all tiles: channel ratios within 0.12.
   A flat mid-tone area, for example in a printed photo, passes these tests in its inside, but not at its border, where the surroundings are brighter. So it forms a connected region of candidates of its own. The paper starts from the brightest region (median luma) among those with at least 10% of the tiles of the largest one. Another region joins when the median luma ratio of its tiles nearest to the paper to the paper tiles next to them is at least 0.85 minus 0.003 for each tile step between them, which allows light that falls off across a printed photo. This repeats until nothing joins; the rest are not candidates.
3. Pick the starting model by coverage, checked in this order. A cell of a 4 × 4 grid counts if 10% of its tiles are candidates.

   | Order | Condition | Model |
   |---|---|---|
   | 1 | fewer than 2% of all tiles are candidates | **None** |
   | 2 | at least 8 cells, touching at least 3 rows and 3 columns | **Curved**: 2nd-degree polynomial |
   | 3 | at least 4 cells, touching at least 2 rows and 2 columns | **Plane**: 1st-degree polynomial |
   | 4 | anything else | **Uniform**: median per channel |

4. Fit the model per channel with 15 rounds of reweighted least squares, weight `1 / (1 + (r / 0.03)²)`. If more than 40% of the candidates miss the fit by over 0.06, go down one step (curved, plane, uniform) and fit again. Uniform is always accepted.
5. Clamp the field per channel to 0.95 × the lowest and 1.05 × the highest value of the tiles that follow the fit (miss it by at most 0.06 in every channel; all candidates if none does). This contains the poor extrapolation of polynomials. A floor of 0.1 only prevents division by tiny values.
6. Output = pixel / field × 0.97, clipped.

The brief used a floor of 0.45. As a limit per channel it would leave a yellow cast in warm light: paper at 0.62 / 0.52 / 0.38 needs a blue field below 0.45.

The plane covers the common page with text on one half and a large photo on the other, where a uniform correction would leave a falloff. The UI names curved and plane together as "uneven light corrected". Using a neighbouring page as reference is left for later; it needs real test pages first.

### 8. Own PDF writer
A streaming writer in plain Kotlin on an `OutputStream`: one JPEG (`DCTDecode`) per page, one content stream, page tree and cross-reference table.
- Why: the platform `PdfDocument` offers no control over JPEG pass-through or invisible text, so files get large and the OCR change would have to replace it. The writer is about 150 lines, keeps only offsets in memory and runs in JVM tests.
- Alternative: PdfBox-Android. Barely maintained, and it keeps the whole document in memory.
- Numbers are formatted independently of the locale. On a German device a decimal comma would break the file.

### 9. Seams for later changes

| Later change | What it uses |
|---|---|
| Edge detection | sets the same outline value the user edits |
| Curved pages | another `PageMap`; new optional field in the page settings |
| PDF import | writes extracted images as photo files of new pages |
| Glare mask | reads the original photo, moved to the page with the same `PageMap` |
| OCR text layer | reads the rendered page; adds a text block to the page's content stream |
| OpenRouter | works on crops of rendered pages; no change here |

### 10. Decoding, memory and threading
- Photos are decoded with `BitmapRegionDecoder`: only the bounding box of the outline, in sRGB, reduced by a power of two.
  - Why not `ImageDecoder`: when it scales, crops or rotates, it first decodes into a second full bitmap (checked in the AOSP source). A rotated 50 megapixel photo would need about 400 MB.
- The reduction is the largest power of two that still leaves at least the output resolution on the axis that sets the dpi. The resampler then reduces by less than 2 on that axis, so bilinear sampling is good enough.
- If the region is still above 24 megapixels, the reduction is doubled. Such a page has at least 6 megapixels left in its bounding box, which is about 250 dpi for an upright A4 page and less for a tilted one. The spec states this limit.
- `BitmapRegionDecoder` has no documented orientation handling. The app reads the orientation with `androidx.exifinterface` 1.4.2 and applies it to **coordinates**, not pixels: one of eight fixed mappings from the upright photo to the stored pixels. No rotated copy is needed. The platform's own `ExifInterface` is not an option, because lint reports it and lint warnings are errors.
- HEIF files can carry the rotation in the container, and the decoder may already apply it. A device test with a rotated HEIC file decides whether the mapping is skipped for HEIF.
- The resampler reads the source through a small interface that copies a rectangle of pixels. The app backs it with the bitmap, tests back it with an `IntArray`. Output is computed in bands of rows. Source and output bitmap must exist together, so the expected peak is about 96 MB + 48 MB plus band buffers. The bitmap for the paper analysis is released before the full decode starts, and the source before JPEG encoding.
- Rendering runs on `Dispatchers.Default`, one page at a time behind a `Mutex`, and checks for cancellation between bands. Waiting for the `Mutex` ends after 60 s with an error, so a stuck decoder cannot block the app forever. A new preview request cancels the previous one.

### 11. Draft storage
One folder in `filesDir` holds the photos and `draft.json`. The JSON is written to a temporary file and then moved into place atomically. It has a `version` field.

Loading has three results:

| Result | What happens |
|---|---|
| Loaded | Photo files that no page refers to are deleted, except a pending capture |
| No file | Empty scan. Nothing is deleted |
| Unreadable (damaged JSON or unknown version) | Nothing is deleted or overwritten. The app explains the problem and offers only "new scan". Adding pages is blocked, because saving would replace the file and the next clean-up would then delete the old photos |

"New scan" first saves an empty draft and then deletes the photos, so an interruption leaves unused files, never pages without photos.

This uses `kotlinx-serialization-json` 1.13.0. The SDK's `org.json` is only a stub in JVM unit tests, and hand-written mapping would be untested or tested against another implementation. The OpenRouter change needs the library anyway. Room is not needed for one document.

There can be more than one activity: another app and the launcher can each start one. All of them share one `ScanSession` per process, like the renderer's gate, because two copies of the scan overwrote each other. It loads once, so a second activity cannot delete a photo that is being written or reset a pending capture, and old export files are removed once, before any export.
- Alternative: `launchMode` `singleTask` or `singleTop`. `singleTask` closes the camera or picker above the activity when the user returns through the launcher, and `singleTop` does not cover that case.

### 12. UI without extra libraries
Two screens: page list and page editor. The editor has two views, outline and result. The current screen is state in one `ViewModel` per activity (created with `by viewModels()`), with `BackHandler` for back. Reordering uses "earlier" and "later" buttons, which work with TalkBack; Compose has no ready-made drag-and-drop reordering. The enlarged view while dragging is `Modifier.magnifier`. Thumbnails come from the app's own renderer with a small `LruCache`, so no image library is needed.

### 13. Export
The PDF is written to a cache file first and then copied to the `CreateDocument` URI. Rendering errors and cancelling therefore rarely touch the target. If the copy fails or is cancelled, the target is deleted when the provider supports it. If the process dies during the copy, a partial file can stay at the target; the app cannot remove it, because it no longer holds the access. Cache files left by such an export are deleted at the next start. The screen stays on during the export. No WorkManager: the job takes seconds to a few minutes in the foreground.

### 14. Tests
- JVM: geometry, resampling, paper field, PDF structure, draft storage, export logic. Test images are generated in code; no scans are committed.
- Device (`connectedDebugAndroidTest`): one small class for what a JVM cannot check: region decoding with orientation, and render, export and reopen with `PdfRenderer`. Needs `androidx.test.ext:junit` 1.3.0 and `androidx.test:runner` 1.7.0, test-only. CI does not run it yet; it is a manual step on an API 35 emulator.

## Risks / Trade-offs

- [A flat, bright area such as sky in a full-page photo or tinted paper is taken for paper] → the UI shows the model used, and correction can be switched off per page. The first real pages show this with sky and spray; no rule that separates them from paper was found (`docs/architecture.md`, findings).
- [Thresholds do not fit real pages] → they are constants in one file; task 5.4 renders real pages before any UI is built, and task 8.2 repeats this in the finished app.
- [Own Kotlin sampler is too slow] → task 5.5 measures it. Over 5 s per A4 page on the owner's phone: use several cores per band before thinking about native code.
- [Wrong page format distorts the page] → custom size in mm. Estimating the format from the photo is unreliable for pages that disappear into a fold.
- [Curved pages stay curved] → known limit; dewarping is the next large item in the roadmap.
- [Glare is not removed and may be taken for paper] → robust fit and clamping limit the effect; glare handling is a later change.
- [The app is stopped during a long export] → the scan is stored, so the user can export again. A partial file may remain (decision 13).
- [Android 17 stops apps that exceed a memory limit] → region decoding, and task 5.5 checks the exit reasons of the app.
- [A page is so large in a very large photo that memory limits its resolution] → accepted and stated in the spec; decoding in strips would remove the limit but decode the photo many times.
