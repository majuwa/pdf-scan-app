## 1. Stored scan
- [x] 1.1 `Shot`, `Page.shots`, `Page.photos`, `halves` with shots, version 3; tests: round trip, literal drafts of version 1 and 2 with every setting, version 4 refused, bad shot name, bad shot outline, clean-up keeps the files of all shots
- [x] 1.2 `renderKey` with shots; tests: literal key of a page without shots equals that of version 2, key changes with each shot and its outline
- [x] 1.3 `ScanSession`: `captureFinished` and `import` with `shotOf`, `removeShot`, `suggestOutline` for a shot, deletion of shared files; tests: page gone, limit, result delivered twice, failed copy, split and delete, new scan during an import
## 2. Alignment (JVM, generated pages)
- [x] 2.1 `Projective`, `ShotMap`, `extended`; tests: known homography recovered, 40 % outliers, too few or collinear points give null
- [x] 2.2 `LumaPicture` and `BlockMatcher`; tests: known shift to 0.2 pixel, other brightness and contrast, blank block, repeated lines without a clear place
- [x] 2.3 `ShotAligner` with confidence. Test pages: words of random strokes with paragraphs, photographed through known homographies. Tests: shift of 8 %, 5 degrees turned, 8 % other size, bent page, with noise and glare in both -> `EXACT`, error at most 1 pixel at 2048; another page, blank page, shift and bend beyond the search -> never `EXACT`; equal lines shifted by one line -> aligned or not `EXACT`; same input gives the same result
## 3. Merge (JVM)
- [x] 3.1 `MergePlan` with labels and the checks of design 10; tests: moved glare, same place, partly overlapping glare with three shots, white box in all shots, other light with a falloff, strong shadow, area outside the other photo, no print nearby
- [x] 3.2 `ShotBlend`; tests: weights sum to one, bands equal the whole page, pixels outside the areas unchanged, error against the page without glare is lower than before
- [x] 3.3 Choice of the single shot; tests for every branch of design 13
## 4. Rendering
- [ ] 4.1 `PageArea` window, merge passes, plan cache and cancelling in `PageRenderer` (new file for the merge); pages with one shot keep their path. Device tests: merged page equals the clean page within a tolerance, EXIF-rotated second shot, unreadable shot, preview and export use the same labels, a page with one shot is pixel-identical to the present result — Code done; the device tests compile but were not run.
- [ ] 4.2 Report, export and model crops use the merged picture; device test that a replaced area is not reported — Code done; the device test compiles but was not run.
- [ ] 4.3 Measure time and peak memory with three 12 MP shots on an emulator and write them down — Not done: no emulator run.
## 5. Screens
- [x] 5.1 Shots in the editor, camera purpose, picker, result line; English and German; TalkBack; tests for the choice of the result text and for the kept page id
## 6. Finish
- [x] 6.1 `README.md`, `docs/architecture.md` (pipeline, draft version 3, merge, limits), `docs/roadmap.md`, `docs/test-plan.md` (phone checks M1 to M5: moved lamp, moved phone, page next to a fold, wrong page, three shots), `CLAUDE.md` if package tasks change
- [ ] 6.2 Full gate, `koverVerifyDebug`, `assembleRelease`, `connectedDebugAndroidTest`, `openspec validate multi-shot-merge --strict` — Gate, `koverVerifyDebug`, `assembleRelease` and validation passed; `connectedDebugAndroidTest` not run.
