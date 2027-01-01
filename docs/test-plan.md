# Test plan

How the app is tested. It was written for the change `capture-to-pdf` and covers its tasks 4.2, 5.4 and 8.2, which were skipped when the change was archived. Performance is not tested. Real photos and their results never go into the repository; findings are written down without the content of the pages.

## Levels

| Level | Runs | Covers |
|---|---|---|
| A. Gate | JVM, CI | geometry, colour, PDF structure, draft, export logic |
| B. PDF tools | JVM, skipped without `qpdf` / `pdfinfo` / `pdftotext` | the PDF is valid for other programs |
| C. Device tests | API 35 emulator or phone | decoding, rendering, export, UI controls |
| D. Real pages | device, own photos | colour model, paper neutrality, proportions |
| E. App walkthrough | device, by hand or `adb` | import, outline, preview, reorder, restart, export |
| F. Phone only | the owner's phone | camera app, flight mode, printed page next to the result |

An emulator without hardware acceleration can run C to E.

## Real page set

Ten pages from nine photos: magazine pages next to a fold, in daylight. Kinds of page that the set must contain:

| Kind | Expected |
|---|---|
| Text page with photos | paper neutral and even, photos not washed out |
| Upper half photo with sky, lower half text | sky not taken for paper, paper even |
| Tinted text boxes on white paper | white paper even, boxes keep their tint |
| Dark full-page photo with light text | no paper found, colours unchanged |
| Bright full-page photo (clouds, spray, snow) | not washed out |
| Large dark photo above text | paper even, photo stays dark |
| Double page in one photo | two entries with their own outline, two results |

Still missing: a book page, warm lamp light, originals in full resolution (the current set was reduced to 3.7 megapixels), HEIC from a phone.

## Checks and pass criteria

| ID | Check | Pass |
|---|---|---|
| B5 | `qpdf --check`, `pdftotext`, `pdffonts` and `pdftoppm` on a retyped page | no error, words once and in order, font embedded as a subset with a Unicode map, ink only for visible words |
| B1 | `qpdf --check` and `pdfinfo` on a generated three-page file | no error or warning, 3 pages, right sizes |
| B3 | `pdftotext` and `pdftotext -bbox` on a page with German words | all words in order, each within 1 pt of its box |
| B4 | merged manifest (JVM) and installed package (device) | of `android.permission.*` only `INTERNET` and `CAMERA`, camera features optional, nothing of `datatransport` |
| C2 | device: recognise a rendered page with known words and export it | words read at their place, found in the PDF by `PdfRenderer` |
| F2 | export German magazine pages in flight mode, search and copy in a PDF viewer | words found and highlighted where they are printed, umlauts right |
| F3 | export twice, then `adb logcat` | no crash or repeated error from the removed reporting components |
| B2 | the same on the PDF of the real pages | as B1, images unchanged |
| C1 | all device tests | pass |
| D1 | blank paper in the result, measured in at least three places of the page | channels at most 0.03 apart |
| D2 | brightness of blank paper outside glare and the fold | 0.90 to 1.0 |
| D3 | printed photos | at most 2 percentage points more clipped pixels than the uncorrected rendering |
| D4 | pages without paper | model `NONE`, or not visibly changed |
| D5 | two pages from one photo | two separate results |
| E1 | import several photos, set an outline, turn, preview, switch correction off | preview follows each change |
| E2 | move, delete, `adb shell am kill`, restart | the scan is the same |
| E3 | export, open the PDF | all pages, right order |
| F1 | at least 10 pages in flight mode, camera app included | D1 to D5 and E1 to E3 pass |

Destroyed areas are a known limit of this version and not a failure.

For the change `glare-report`, on real photos of glossy pages (none of this was run yet):

| ID | Check | Pass |
|---|---|---|
| H1 | report of pages with glare spots | every washed-out area is listed, and its position is right |
| H2 | evenly lit pages with sky, tinted boxes and striped tables, "reduce glare" on | few areas in the report; no printed area darkened visibly |
| H3 | compare the result with "reduce glare" off and on under mild sheen | dark parts darker, no edge, ring or patch visible, nothing invented |
| H4 | share the report; TalkBack on the report screen | the text arrives; pages and buttons are announced |

For the change `page-shape`, on real photos (none of this was run yet):

| ID | Check | Pass |
|---|---|---|
| G1 | import pages on a plain dark table | the suggested outline is on the page, or the default one is used; never a wrong one |
| G2 | page next to a fold | text lines near the fold are about straight after at most one drag per edge |
| G3 | split a double page, delete one half, restart | the other half stays with its photo |
| G4 | TalkBack on the outline view | the bend actions and both buttons are announced and work |

For the change `llm-reading`, by hand with a real key (none of this was run; the tests use a fake service):

| ID | Check | Pass |
|---|---|---|
| L1 | read a real page with glare | every model ID accepted, also with `data_collection: deny` and with strict privacy |
| L2 | compare the text with the printed page | no wrong word that the report does not list |
| L3 | compare the shown cost with the OpenRouter activity page | equal |
| L4 | without a key and before consent, watch the network | nothing is sent |

For the change `in-app-camera`, on a phone (none of this was run yet):

| ID | Check | Pass |
|---|---|---|
| CAM1 | hints on real pages: a glare spot, a shaky phone, a tilted phone, an evenly lit page | the right hint, none on the good page, no flickering |
| CAM2 | refuse the permission once and for good, then grant it in the settings | explanation and buttons as described; the camera starts after returning |
| CAM3 | photos in portrait, landscape and reverse landscape | preview and page upright |
| CAM4 | "Camera app" from the camera screen, and "Open camera app" without the permission | the photo becomes a page; without permission no crash |
| CAM5 | a phone call or another camera app during a capture and while the screen is open | message, no stray page, the camera comes back |


For the change `multi-shot-merge`, on a phone with real glossy pages (none of this was run yet; about 10 page pairs with moved light are needed before the thresholds can be trusted):

| ID | Check | Pass |
|---|---|---|
| M1 | two shots with the lamp moved, phone about still | the glare is replaced; no doubled or cut letters and no visible seam |
| M2 | the same with the phone moved and turned a little | as M1, or one shot is used alone and the app says so |
| M3 | a page next to a fold | never doubled print; partial merge or one shot is fine |
| M4 | a shot of another page by mistake | named as not matching and not used |
| M5 | three shots; time until the preview shows | as M1; write down the time per shot |

For the change `scan-library`, on a device (none of this was run yet; the new device tests were only compiled):

| ID | Check | Pass |
|---|---|---|
| S1 | install the version before, scan pages, read some with AI, then update | the scan is open with all pages, settings and readings; nothing is read again |
| S2 | open the camera app, update the app, then confirm the photo | the photo is a page of that scan |
| S3 | delete a scan in a second activity while the first exports it | the export fails with a message and leaves no file, or is complete |
| S4 | stop the app during the delete of a large scan | at the next start the scan is complete or gone |
| S5 | turn on "Don't keep activities"; take a photo with the camera app, pick photos and export from a scan that is not the newest | each lands in or comes from that scan |
| S6 | list of scans with TalkBack, German and dark mode | rows and buttons are announced with the name of the scan |

For the change `rebuild-mode`, on real pages and a phone (none of this was run yet; the device test was only compiled):

| ID | Check | Pass |
|---|---|---|
| R1 | retype real magazine pages; compare every retyped word with the print | no wrong word, or each one found with "Mark retyped words" |
| R2 | compare each retyped page with its page image, part by part | nothing printed is missing: page numbers, dots, commas, dashes, footnote signs, umlaut dots, thin rules, pale print, bright parts of photos |
| R3 | pages with serif type, tinted boxes, tables, underlined words, a full-page photo | they stay pictures, at least where retyping would change them |
| R4 | zoom, tap a word, the word list with TalkBack, German | the word changes back and forth, in the preview and in the PDF |
| R5 | time and memory of preview and export on a phone | write them down |
| R6 | search and copy in a PDF viewer | words found where they are, in reading order |

For the change `background-fill`, on real photos of glossy pages (not run):

| | Check | Expected |
|---|---|---|
| F1 | switch filling on for pages with spots on sky and tinted areas; compare with the original at full zoom | filled spots match their surroundings without ring or edge; note how many spots qualify |
| F2 | pages with white boxes, clouds, sun, pale print, text on tinted areas, spots beside captions and page numbers | nothing printed is covered; each case that is, is a bug |
| F3 | export with and without text, and the report | the same areas as in the preview, each listed |
