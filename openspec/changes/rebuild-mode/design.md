## Principle
Nothing is removed from the page unless it was retyped with certainty or is blank paper. The original picture is the fallback for every word, area and page.

## Decisions

1. **One picture behind the text, no separate picture objects.** The page is rendered as today. In that picture blank paper and the retyped words are painted white. It is stored as the one JPEG that fills the page, and the vector text is drawn over it. Photos are thus the rectified image regions at full resolution, and there is no overlap or order of regions to get wrong.

2. **Setting.** `Page.rebuild: Rebuild? = null`, raise `Draft.VERSION`.
   ```kotlin
   @Serializable
   data class Rebuild(val key: String, val keep: List<Box> = emptyList())
   fun Page.rebuildKey(format: PageFormat) = "${renderKey(format)}|$OCR_VERSION|$REBUILD_VERSION"
   fun Page.activeRebuild(format: PageFormat): Rebuild? = rebuild?.takeIf { it.key == rebuildKey(format) }
   ```
   The switch is an approval of what the user saw. When outline, turn, photos, correction, glare reduction, format or a version changes, the key no longer matches, and the page is the page image again until the user switches it on once more. The switch then shows off, with a note if `rebuild != null`. The halves of a split page have other keys, so they start as page images. `keep` holds the boxes of words that the user put back.

3. **Font.** `NotoSans-Regular.ttf`, unhinted, unchanged, as a Java resource beside `glyphless.ttf`: `app/src/main/resources/de/majuwa/android/pdfscan/pdf/NotoSans-Regular.ttf`.
   - Source: https://raw.githubusercontent.com/notofonts/notofonts.github.io/e0ddd89f2ace818daaa29029b6f19374b8ce4d77/fonts/NotoSans/unhinted/ttf/NotoSans-Regular.ttf
   - 431364 bytes, SHA-256 `f3961a9cde016d41a4879aecda1474d3a36d6bf54fa0e4643de029cc2248b0e8`
   - Licence text: https://raw.githubusercontent.com/notofonts/latin-greek-cyrillic/2c06cdbe75ce8e1666e67d4cde87fc84c8b22ff3/OFL.txt, SHA-256 `cee9892f9f0cc8fe882c9e9537ee6a89621d86ee7ceaf70b02e2b2b1c25c061a`, stored as `NotoSans-OFL.txt` in the same folder and named in `NOTICE`.
   - OFL 1.1 allows bundling with software of any licence; the font itself stays under the OFL. Embedding in a document does not put the document under it. The notice declares no Reserved Font Name, so a subset may keep the name. `fsType` is 0 (embedding allowed).
   - Facts checked in the file: 1000 units per em, 3884 glyphs, `numberOfHMetrics` 3884, long `loca`, no `cvt`/`fpgm`/`prep`, `cmap` (3,1) format 4, bounding box -621 -389 2800 1067, ascent 1069, descent -293, cap height 714. Umlauts are composite glyphs.

4. **`pdf/TrueTypeFont.kt`** reads the table directory, `head`, `maxp`, `hhea`, `hmtx`, `loca`, `glyf` headers and `cmap` format 4. It offers `glyph(char): Int`, `advance(glyph)`, `bounds(glyph)` (xMin, yMin, xMax, yMax) and
   `measure(text): TextMetrics?` with advance, left bearing, ink width, yMin, yMax in thousandths. `measure` is null when a character has glyph 0, or is a control character, a surrogate, a combining mark or U+00AD. Text is NFC-normalised first.

5. **Subset** (`TrueTypeFont.subset(glyphs)`), glyph ids unchanged:
   - Closure: glyph 0, the used glyphs, and recursively the components of composite glyphs (flags ARG_1_AND_2_ARE_WORDS 0x1, HAVE_SCALE 0x8, MORE_COMPONENTS 0x20, X_AND_Y_SCALE 0x40, TWO_BY_TWO 0x80).
   - New `glyf` with only these glyphs, each padded to 4 bytes; new long `loca`, where every other glyph is empty.
   - Copy `head`, `hhea`, `hmtx`, `maxp`. Write the tables sorted by tag, 4-byte aligned, with checksums; set `head.checkSumAdjustment` (0 while summing, then `0xB1B0AFBA - sum`).

6. **PDF font.** Resource `/F1`, reserved with the first retyped page, written in `finish()`, when all used glyphs are known. Six reserved object numbers become five: the map is `/Identity`.
   - Type0: `/BaseFont /AAAAAA+NotoSans-Regular /Encoding /Identity-H`, with `/ToUnicode`. The tag is six capitals from a hash of the used glyph ids.
   - CIDFontType2: `/CIDToGIDMap /Identity /DW 0 /W [gid [advance] ...]` for each used glyph.
   - Descriptor: the numbers of decision 3, `/Flags 4 /ItalicAngle 0 /StemV 80 /FontFile2`.
   - `/FontFile2`: Flate, `/Length1` is the size before compression.
   - `/ToUnicode`: `beginbfchar` blocks of at most 100, glyph id to UTF-16 of the first character that used it.
   The glyphless font F0 stays for invisible words. A file without retyped pages must be byte for byte what it is today.

7. **Types** (package `text`):
   ```kotlin
   /** A word at its place; null [face] means invisible, the picture shows it. */
   data class SetWord(val word: Word, val left: Double, val baseline: Double, val width: Double, val face: Face?)
   data class Face(val size: Double, val stretch: Double, val colour: Int)
   data class SetLine(val words: List<SetWord>, val size: Double)
   data class SetPage(val lines: List<SetLine>)
   ```
   `left`, `width` are fractions of the page width; `baseline`, `size` of the page height.
   In the content stream a visible word is `0 Tr r g b rg /F1 size Tf stretch Tz 1 0 0 1 x y Tm <gids> Tj`, an invisible one `3 Tr` with F0 as today, but with the size and baseline of its line. The space that follows a word is written with it. Lines without a retyped word are written by the present code. Every line stays in reading order.

8. **Which words may be retyped** (package `rebuild`, `RebuildPlanner`, plain Kotlin on a `PixelSource`). All of these must hold, else the word stays a picture:
   1. Its recognition confidence is at least 0.80. This is stricter than the 0.60 of the report.
   2. It is not uncertain, does not overlap a glare part, and no reading of a model lists it. For that, `Corrected` gets `listed: List<List<Boolean>>`, parallel to `text.lines` and their words, filled from `ReadWord.listed`. Words that only a model read are always listed, so they are never retyped: their place is a guess.
   3. `measure` knows all its characters.
   4. Its box can be cleaned (decision 9): only paper around it.
   5. Its shape fits the text (decision 10). This catches lost and merged letters.
   6. It does not touch a picture (decision 11).
   7. The user did not put it back (the centre of a `keep` box lies in it).

9. **Cleaning a box.** Ink: luma below 0.80 or max minus min channel above 0.15. Each side moves outwards pixel by pixel until its row or column has less than 2% ink: up and down at most 0.25 of the box height, left and right at most half the gap to the next word of the line, else 0.25 of the height. Repeat the four sides once. Then every side must also have a median luma of at least 0.90 and a median chroma of at most 0.06. A side that finds no clean place fails the word. So text in tinted boxes, underlined words, table lines and overlapping letters stay pictures.

10. **Setting a line.** Ink bounds of a word are the first and last row and column with ink in its cleaned box.
    - Size of a line: median over its words of `ink width / font ink width`, from words with at least 3 characters, else of `ink height / font ink height`. When it is within 10% of the median of its OCR block, use that median.
    - Stretch of a word: `ink width / (font ink width * size)`; it must be within 0.75 to 1.35. Words of one or two characters use 1.0 and are centred on their ink.
    - Ink height divided by `font ink height * size` must be within 0.6 to 1.6.
    - Baseline of a word: ink bottom plus `yMin * size` (yMin is negative for descenders; y grows downwards). Baseline of a line: Theil-Sen line through these with 3 words or more, else the median; slope at most 0.03. A word further than 0.15 of the size from it fails.
    - Size within 5 to 60 points.
    - Colour: median of the darkest 30% of the ink pixels; black when its luma is below 0.45 and its chroma below 0.12.
    After words failed, size and baseline are not computed again.

11. **What stays of the picture.** Tiles of 2 mm (at least 4 pixels). Pixels in cleaned boxes of accepted words do not count. A tile is blank when all its pixels are excluded, or the 2nd percentile of luma is at least 0.86, the mean at least 0.93 and the mean chroma at most 0.05. All other tiles and all tiles under glare are kept.
    1. Kept tiles grow by one tile.
    2. Blank groups that do not reach the page border are kept, because they are light parts of pictures.
    3. A connected group of at least 4 cm² with at least 30% ink pixels is a picture; its whole bounding box is kept, so that a bright sky does not lose its edge.
    4. Accepted words that touch a picture box are given back, and their boxes are kept.
    Painted white are the blank tiles and the cleaned boxes of accepted words, nothing else.

12. **When the whole page stays the page image** (`Fallback` with a reason): no paper white was found or the correction is off; the text could not be read; no word can be retyped; pictures cover more than 60% of the page. Preview and export both show the page image with its invisible text then.

13. **Order of work.** `render/PageFinisher.finish(page, format)` is used by preview and export:
    1. `ReportBuilder.reading` gives the stored reading or makes and stores one. It needs one full rendering for the OCR, which consumes the bitmap.
    2. The page is rendered again at full size. The plan is always made at full size, so the preview equals the export.
    3. Plan, paint white in bands with `getPixels`/`setPixels`, then encode or draw.
    Only one page bitmap exists at a time. Planning and painting run on `Dispatchers.Default`, check for cancellation per band and per line, and are outside the render gate, as encoding is today. Make `BitmapPixelSource` internal for this.

14. **Export.** `PdfExporter` gets `finish: suspend (Page, PageFormat, Boolean) -> EncodedPage? = { _, _, _ -> null }`; null means the present path. `EncodedPage` gets `set: SetPage? = null`, and `PdfWriter.addPage` takes it. When the text of a page with an active switch cannot be read, `finish` throws `OcrException`, so the user gets the known question. "Export without text" writes page images only, and that dialog says so.
    If a page has an active switch, a dialog names these pages before the file dialog: "Pages 2 and 5 contain retyped text. A wrong word would be visible. Did you check them?" with "Export" and "Cancel".

15. **Preview.** In `ResultView`:
    - Switch "Retype text". It sets `Rebuild(rebuildKey)`, so the first thing the user sees is the preview.
    - With it on: a choice "Retyped / Original", a switch "Mark retyped words" (on at first, a pale tint behind each retyped word, screen only), a line "Retyped words: 312, kept as picture: 14", or the reason for the fallback.
    - Zoom from 1x to 6x and pan with Compose `transformable`; reset when the page changes. A tap maps to page fractions; a retyped word under it goes into `keep`, a kept one is taken out. For TalkBack a list "Retyped words" offers the same as buttons per line.
    - The text is drawn on an Android `Canvas` with the same font file: `Font.Builder(ByteBuffer)`, `Typeface.CustomFallbackBuilder`, `textSize`, `textScaleX`, `fontFeatureSettings = "'kern' 0, 'liga' 0"`. Drawn at full size, then scaled to 2048 pixels.
    Thumbnails always show the page image.

16. **AI reading.** It can only take words out of the set, because a retyped word needs a confident recognition and no doubt of a model. Which words can be set, their sizes and baselines come from the recognition alone, so that a doubt never moves or adds another word. A later reading that doubts fewer words than the one before withdraws the approval.

17. **Thresholds** are in `RebuildThresholds`, all untuned. Changing one raises `REBUILD_VERSION`.

## Risks
- A word that was recognised wrongly with high confidence and a similar width is visible. The switch, the preview, the export question and the report are the only protection.
- Print that is nearly as light as paper can be taken for blank and is lost. The original can be compared in the preview.
- All text looks like Noto Sans Regular; bold and italic are lost.
- ML Kit's confidence is not calibrated for this use.
- At the edge of a cut-out, paper (0.97) next to white (1.0) can show a faint border.

## As built
The plan of decisions 8 to 11 could lose print without a trace in several cases, so these limits are stricter. Where the code differs:

- **Blank tiles (decision 11).** The plan's 2nd percentile ignores about 11 pixels of a 2 mm tile at 150 dpi more, at 300 dpi: a full stop or a decimal point. A tile is blank only without any pixel below 85 % brightness or with a chroma above 0.12, with at most 0.5 % of pixels below 91 % (or chroma above 0.08), and a mean of at least 0.94.
- **Marks (new, decision 8).** A width check does not see a lost full stop, hyphen or footnote sign in a long word, which would be painted away with it. The connected marks of the ink in the cleaned box are counted: not more than the characters of the text have, not more small ones than they explain, at least one small one per umlaut (so that "a" for "ä" stays a picture), and no run of ink longer than twice the ink height (rules, strikes). Letters that touch make fewer marks, which passes.
- **Cleaning (decision 9).** A side moves until its row or column has no ink at all, not less than 2 %, so that no mark is cut. Pale pixels away from the ink (pencil, a stamp) refuse the word. A word whose cleaned box covers more than a quarter of the box of another word is refused. Up to two more rows of ink-free paper are painted for the soft edge.
- **Signs alone (decision 8).** A word without a letter or digit stays a picture.
- **Order (decision 10).** A line whose words do not go from left to right is not retyped.
- **Models (decision 8).** Besides `Corrected.listed`, a word of a page that a model read is retyped only when its text and box are those of the recognition.
- **Put back words** are boxes in fractions of the page. They are kept when retyping is switched on again only while outline, turn, format and shots are the same; else they are forgotten, and the page says so. Splitting a page drops the approval of both halves. The key of the approval also names `GLARE_VERSION`.
- **Font objects.** Glyph numbers are the codes of the text (`/CIDToGIDMap /Identity`); the five objects are written at the end.
- **Preview (decision 15).** The mark tint is drawn over the word boxes on screen. The word list is a dialog with one button per word, and putting back works from it and by tapping.
- **Code.** `PageFinisher` returns the rendered page with the plan; `PdfExporter` gets it as `retype`, asked only in an export with text. The preview shows "the text could not be read" also when the page cannot be rendered.

Not verified: nothing ran on a device or emulator (`RetypeDeviceTest` was only compiled), and no real page was tried. The bitmap being recycled after a failure or cancel (task 3.5) has no test. Remaining ways to lose print: a mark that touches a letter of a retyped word and keeps the number of marks within what the text explains; a lost full stop in a word whose own i dot is merged with its stem; print lighter than about 93 % brightness; bright colourless parts at the edge of a picture.

After the review (`REBUILD_VERSION` 2):

- **Tinted boxes.** The pixels of a cleaned box that are no ink must have a median luma of at least 239 of 255 and chroma of at most 13, as a blank tile has. (The first fix asked this of each side and refused most words with a stem at a side on the device: a side can be the soft edge of the stem.)
- **Recognised words that are not set** keep their tiles, however pale they are, also when a model changed or dropped them.
- **Marks have a place.** Letters that touch make fewer marks, which left room for a lost sign. A mark that stands alone high above the baseline, or alone low, is now accepted only as often as the text has a character there.
- **Faint print** beside the ink is excused only near marks of more than one pixel.
- **Memory.** The preview loads the finished page after the page image, and an abandoned bitmap is recycled.
- **Report.** When the filled areas of a page cannot be determined, the report says so instead of listing none.

A lost sign can still hide in a word when it touches a letter, or when it stands on the line and is as tall as a letter while two other letters touch.