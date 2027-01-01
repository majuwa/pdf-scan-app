## Principle
Nothing printed is ever covered or invented. A spot that stays is a blemish; a covered word or picture detail is damage. Every doubt leaves the spot.

## Decisions

1. **A fitted plane of colour, not diffusion or copied patches.** Copying patches made a second bird in the manual trial; diffusion can smear an edge. The surroundings must fit a plane per channel, so the plane itself is the fill. It cannot draw an object. LaMa (208 MB) is not used for the same reason and for its size.

2. **Setting.** `Page.fillBackground: Boolean = false`, draft version 6. It is not part of the render key: the fill comes after rendering, so readings and paid AI answers stay valid. OCR, glare detection and uploads to a model always see the unfilled page. The halves of a split page start without it.

3. **Measured on the pixels that are filled.** `PageFinisher` renders the page at full size and runs `BackgroundFill.candidates` on that bitmap, for preview and export alike. No stored patch is ever applied, so a patch cannot be stale (for example after a further shot that could not be read earlier can be read now and shows real print under the spot). For the report, `PageRenderer.read` runs the same function on the same full rendering and stores the areas only: `PageReading.fill: FillAreas(version, areas, aspect)`. A reading without them is made again only for a page with the switch on.

4. **Which spots** (`fill/BackgroundFill`, values from 0 to 1, limits in `FillThresholds`):
   - The glare mask is judged. The group is at most 3 % of the page, its bounding box at most 8 %.
   - Up to 1 tile around the group is filled, over the next tile the fill fades out, and the two tiles beyond are the surroundings. All of this lies on the page and holds no other glare.
   - Everything is measured in blocks of about 0.3 mm, every one of them, with no share that may fail.
   - Surroundings: every block within 0.035 of the plane, every pixel within 0.12, neighbouring blocks and their slopes differ at most 0.03.
   - Spot and fade: nothing darker than the plane (block 0.02, pixel 0.06, in every channel), because glare only adds light; neighbouring blocks and slopes differ at most 0.015 more than in the surroundings, and never more than 0.03; no block with a wider spread of pixels than around it plus 0.04. Letters, lines and edges fail here.
   - At least 5 % of the blocks of the group are washed out: luma 0.95 or more and 0.08 above the plane. A tint, a soft cloud or mild sheen does not pass.

5. **Text keeps an area from being filled** (`awayFromText`). The texts are the recognition and, when there is one, the text after models read the page, both. An area is dropped when it overlaps a word box grown by 2 median line heights, or the box of a text block grown by 1.5 of them, in all directions. Without a single word nothing is filled.

6. **Applying** (`FillPatch.apply`). The plane, clamped to the range of the surroundings, plus grain (at most 0.02) from a hash of the pixel position. A pixel darker than the plane by more than 0.06 is left, whatever it is.

7. **Order.** Render, fill, then retype.

8. **Export.** `PdfExporter.finish` handles retyped and filled pages. The text layer of a filled page is that of the reading, made on the unfilled page. In an export without text, the stored reading says where the text is; without one nothing is filled.

9. **Report.** `PageReport.filled`, only for pages with the switch on: "Filled, not from the photo: top, left. Something may have been printed there." The glare area stays listed too.

10. **Preview.** Switch in the result view; a choice "Filled / Original" (or "Retyped / Original"), and "Filled areas: 2", "No area can be filled safely" or "the text could not be read". Thumbnails show the unfilled page.

## Differences from the roadmap plan
- No patches are stored (decision 3); the plan stored coefficients and applied them later.
- The limits are stricter: all blocks must pass instead of 99 %, a slope check replaces the standard deviation in cells, the spot must be washed out instead of differing by 0.02 on average, nothing darker than the surroundings is accepted, and the halo of one more tile is checked.
- Both texts are used, not only the one of the PDF, so that a word a model replaced or dropped still protects its place.

## Risks
- Something printed may have been completely hidden, for example a page number. The app cannot know; hence off by default, listed in the report, comparable in the preview.
- Print under glare that is faded to within about 1.5 % of its surroundings passes and is covered. It can hardly be seen before.
- A perfectly smooth, nearly white printed glow (a sun, a soft cloud) in an even sky, away from text, cannot be told from glare.
- A line that the recognition missed further than 2 line heights from all text is protected only by the structure checks.
- The limits are strict and untuned: many visible spots stay, above all on grainy photos, at sharply bounded glare and where a wide halo surrounds the spot. On corrected white paper there is little to fill.

After the review: `PageReport.fillUnknown` says that the areas of a filled page could not be determined, and the result view says when the filled page cannot be shown.