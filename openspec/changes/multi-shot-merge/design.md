## Context
A page has one photo and one outline. The renderer decodes one photo at a time under a gate, at most 24 MP decoded and 12 MP written. Glare detection, sheen reduction, paper white, recognition and crops all work on the picture that the resampler gives.

## Decisions

1. **Model.** In `draft`:
   `@Serializable data class Shot(val photo: String, val outline: Quad? = null)` and `Page.shots: List<Shot> = emptyList()` (the further shots; `Page.photo` stays the first one). `Page.photos: List<String>` lists all files. `MAX_SHOTS = 3` including the first.
   `Shot.outline` is null until one was found or set. `quarterTurns`, correction and glare reduction apply to the whole page.

2. **Format version 3.** `Draft.VERSION = 3`. Versions 1 and 2 only lack the optional field, so `version in 1..3` with today's decoder reads them; `repaired` writes the new version at the next save. An older app sees version 3 as unknown and keeps the data untouched.
   `DraftStore`: `load` keeps the files of all shots; `isUsable` checks the names of all shots; `repaired` sets an invalid shot outline to null and drops shots beyond the limit from the list only after the draft was read (their files go with the next clean-up).

3. **Render key.** `RenderInput` gets `shots: List<Shot> = emptyList()` and `merge: Int? = null` (`MERGE_VERSION`, set only when there are shots). The default `Json` leaves out default values, so the key of a page with one shot stays the same text, and paid model readings stay valid. A test holds the literal key of version 2. `RENDERER_VERSION` is not raised.

4. **Session.**
   - `captureFinished(success, photo, shotOf: String? = null)`: with `shotOf` the photo becomes a `Shot` of that page; when the page is gone or full, the file is removed and the result is `Nothing`.
   - `addShots(id, sources): Int` copies like `import`, up to the limit, and returns how many could not be added.
   - `removeShot(id, photo)`, `suggestShotOutline(id, photo)` (only while the shot's outline is null).
   - `delete`, `uses` and `remove` work on `Page.photos`: a file is deleted only when no page uses it in any role.
   - `Page.halves` splits the outline of each shot too. A shot outline that cannot be split becomes null. Both halves share all files.

5. **Files in the renderer.** `PageRenderer.render(photo, page, ...)` keeps its signature. The other shots are `photo.resolveSibling(shot.photo)`: all photos of a scan lie in one folder. A shot that cannot be read counts as not matching; only an unreadable first photo fails the page.

6. **Maps.** A shot `k` gets a map `Bk` from the page (u, v in 0..1, after the trim of the first outline) to its upright photo.
   Start: with an outline, the map of that outline (turned and trimmed like the first); without, the map of the first shot, because the shots are usually taken one after the other from nearly the same place.
   Every correction is a homography `G` in the space of photo `k`: `Bk := G after Bk`. The curved shape of the page comes along from the outline, and nothing has to be extrapolated beyond the page. Afterwards a small smooth offset grid `E` (9 x 12 nodes, bilinear) is added in photo space.
   Classes in `imaging`: `Projective` (3x3, `apply`, `after`, least-squares `fit`), `ComposedMap : PageMap`. For search positions slightly outside the page, `extended()` continues a `PageMap` linearly from its edge.

7. **Pictures for the alignment.** `LumaPicture(values: ByteArray, width, height)` with a pyramid made by averaging 2x2.
   - Reference: the page rendered from the first shot without any correction, long edge 2048 (3 MB), halved to 1024, 512, 256.
   - Donor: the whole upright photo `k`, long edge at most 3072 (7 MB), with its pyramid; per level the smallest picture that still has at least one pixel per page pixel is read, so that nothing aliases.
   Both are filled in bands of 128 rows through `withPagePixels`. The colour bitmap is recycled before matching starts.

8. **Matching.** `BlockMatcher` compares blocks with the zero-mean normalised cross-correlation, which ignores brightness and contrast.

   | Long edge | Block | Step | Search | Purpose |
   |---|---|---|---|---|
   | 256 | 32 (every 2nd pixel) | 16 | ±26 | find the page, about 10 % of its height |
   | 512 | 32 | 24 | ±6 | same page or not |
   | 1024 | 48 | 32 | ±6 | homography and first offsets |
   | 2048 | 64 | 64 | ±4 | offsets, then check |

   - A block has texture when its standard deviation is at least 0.04 of the range. Blocks that touch glare in either shot are left out from 1024 on.
   - A match needs a correlation of at least 0.7 and a lead of 0.05 over the best place more than 2 pixels away, so that repeated lines do not count. The place is refined below a pixel with a parabola in x and y.
   - `G` is fitted with RANSAC (200 rounds, `Random(1)`, 4 blocks each; inlier limit 2 pixels, at 1024 4 pixels), then with least squares over the inliers. The seed is fixed: equal input gives equal pictures.
   - `E` at 1024 and 2048: only blocks within 1.5 pixels of the median offset of their neighbours; Gaussian weights with the width of one cell, drawn towards zero where there are no blocks; at most 1 % of the page.
   `solve` in `Fit.kt` becomes `internal` for the fit.

9. **Confidence.** Result per shot: `NOT_MATCHED`, `ROUGH` or `EXACT`.
   - Not matched: at 256 fewer than 12 inliers or less than 40 % of the matched blocks, or at 512 fewer than 20 or less than 50 %, or the four page corners no longer give a valid convex shape.
   - Exact: with `E` applied, the blocks at 2048 are matched once more. A block is *verified* when its correlation at the expected place is at least 0.8 and the best place is at most 1 pixel away (about 0.15 mm on A4). Needed: at least 24 verified blocks, at least 70 % of all blocks with texture outside glare (blocks without a match count against it), and at least 50 % in every quarter of the page that has 4 or more such blocks.
   - Rough: everything between. The shot shows the same page and its map is good enough to cut it out, but not to put pixels next to those of another shot.
   A page with little print does not reach `EXACT`. That is intended.

10. **Which tiles are replaced.** On the tile grid of `GlareMask` (14 pixels at 1024), with a mask per shot, made from shot `k` rendered through its final map:
    1. An area is a connected group of the first shot's mask, grown by one tile.
    2. A tile of shot `k` is clean when the shot is `EXACT`, the tile lies inside photo `k`, and neither it nor a neighbour is in the mask of `k`.
    3. Per area the shot with the most clean tiles is taken, the lower number at a tie; tiles it does not have are taken from the other shot.
    4. Per area and shot all checks must pass, else those tiles keep the first shot:
       - *Alignment nearby*: of the blocks with texture within 5 tiles, at least 3 are verified and at most 25 % are not. With no texture nearby the area is not replaced.
       - *Light*: per channel the ratio first/other of the 90th percentile, on tiles 2 to 4 steps outside the area that are clean in both. At least 6 tiles. A plane through the ratios (`reweightedFit`), limited to the range seen, is the gain. Rejected when the median lies outside 0.4 to 2.5 or the 90th percentile is more than 1.25 times the 10th.
       - *Benefit*: glare only adds light, so the adjusted other shot must be darker inside the original group by at least 0.02 on average. A white box taken for glare in both shots fails this and stays.
    Result: `MergePlan` with the maps, a label per tile (0 = first shot) and the gains.

11. **Seam.** The weight of a shot at a tile corner is the share of the four tiles around it that carry its label. Inside a tile it is bilinear, then sharpened with smoothstep between 0.35 and 0.65, so that two shots mix over about 1 mm only. The growth by one tile puts the seam outside the glare. Shots are put on one after the other with `a_k = w_k / (w_0 + ... + w_k)` (0 when the sum is 0). Class `ShotBlend`, applied to a band like `SheenReduction`.

12. **Everything after it stays.** The merge gives a picture in the light of the first shot. Glare detection, sheen reduction, paper white, recognition and model crops then work on it as before, on the merged analysis picture. The report thus lists only the glare that is left.

13. **Fallback to one shot.** When no tile was replaced, one shot is used alone: the first, unless another is `ROUGH` or `EXACT`, holds the whole page, and has at most half as much glare, while the first has glare on at least 0.5 % of its tiles. The first shot also stays when glare could not be judged. A shot that was not matched is never used, however clean it is, because it may show another page. The page size always comes from the first shot.

14. **Memory.** At most one decoded photo and one output bitmap at a time, as today:
    1. first shot -> output bitmap, uncorrected; recycle its photo;
    2. per further shot with labels: decode only the part of the photo under those tiles (`PageArea` gets a `window: PageRect` for `covering()`), blend in place, band by band; recycle;
    3. sheen reduction and paper white in place.
    Pages with one shot keep the present single pass. The alignment holds about 20 MB of byte arrays per shot and frees them before step 1.

15. **Time.** Estimated 1 to 3 s per further shot on a phone, once. `PageRenderer` keeps the last 32 plans in memory, keyed by photo, outline, turns, shots and format; correction and glare reduction do not matter. The cache is only touched inside the gate, so it needs no lock. Thumbnail, preview and export share the plan and therefore the result.
    The work has a fixed upper bound. There is deliberately no time limit that changes the result: preview and export could differ. Cancelling is checked per row of blocks and per band through a `check: () -> Unit` argument, so `imaging` needs no coroutines.

16. **What the user sees.** `RenderedPage.merge: MergeSummary?` (state per shot, number of replaced areas, the shot used alone) goes to `PageImage`.
    - Outline view: with further shots a row "Shot 1, 2, 3"; it shows that shot's photo and outline in the existing `OutlineView` (by passing a `Page` with that photo and outline; a shot without an outline starts with the page's). "Add shot" opens the camera or the photo picker; "Remove shot" asks first. The first shot cannot be removed.
    - "Straighten" acts on the shown outline; "Split" is only offered for shot 1.
    - Result view: one line about the merge, and, when glare is left and there is room for a shot, the advice to add one with the light from another side.
    - Camera: `Screen.Camera(shotOf = id)` shows "Same page, same position, light from another side". After the photo the editor opens in the result view.
    - Picker: `PickMultipleVisualMedia(2)` as a third registration in `MainActivity`; the page id is kept in the `SavedStateHandle`.

## Risks
- Hand-made light changes also move shadows. A soft shadow of the hand in the other shot can be copied with the area; the light check catches only strong ones.
- Pages that bend differently between shots match only in part; those areas are refused.
- Mild sheen that the detector misses is not replaced.

## As built
Where the code differs from the decisions above:

- **Coarsest level (decision 8).** Blocks of 16 pixels, step 12, every pixel, instead of 32 pixels at every second one. On the generated pages the larger blocks did not match a shot turned by 5 degrees or 8 % smaller: at this size the lines of text are a few pixels apart, and the turn inside one block was enough to lose the correlation.
- **One more check on the seam (decision 10).** On the tiles around the glare, where two shots mix, their print is compared in windows of 28 pixels of the analysis picture. A window fails with a correlation below 0.7 or a shift of more than 1 pixel; more than 10 % failed windows refuse the area. Reason: a bulge of the paper that lies only under the glare passed the other checks and left the print about 0.6 mm off where the shots mix. The check also refuses some areas that were only about 0.3 mm off.
- **Verification (decision 9).** Blocks that lie outside the other photo are left out of the count, so that a shot that cuts off a margin can still be exact. An offset needs at least two neighbouring blocks to count.
- **Session and view model (decision 4).** `import(sources, shotOf)`, `captureFinished(success, photo, shotOf)` and `suggestOutline(id, shot)` take the page as a further argument instead of new `addShots` and `suggestShotOutline`. `removeShot` is an extension in `draft/Shots.kt`. The page of a capture with the camera app and of a picker request is kept in the `SavedStateHandle` through `ui/ShotTarget`.
- **Result lines (decision 16).** Also "No glare to replace" when a shot matched and the first one has none. The advice to add a shot is also shown on a page with one shot. The text for a shot that does not match puts the number last, because Lint asks for a plural otherwise.
- **Plan cache (decision 15).** A plan is not kept when a shot could not be read, so that it is tried again.

Measured on generated pages only. A shot that is only shifted, turned or resized is aligned to within 0.1 pixel at 2048; with a bend of 0.4 % of the page to within 1 pixel where the page has print (up to 2 pixels in the margins without print). On this build machine one further shot takes about 2 s on the JVM; time and memory on a phone or emulator were not measured (task 4.3).
- **After the review (`MERGE_VERSION` 2).** When a shot does not match from its own outline, the outline of the first shot is tried, then both turned by quarters: the suggested outline can be that of the whole spread, and a photo can be turned. Two further shots that get tiles of one area are compared where those meet, because neither was compared with the other under the glare; the one with fewer clean tiles is left out when they differ. Which shot the page is made of is told by number, so that a kept plan renders the same as a new one.