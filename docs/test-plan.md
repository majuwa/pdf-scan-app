# Test plan

How the app is tested. It was written for the change `capture-to-pdf` and covers its tasks 4.2, 5.4, 5.5 and 8.2, which were skipped when the change was archived. Real photos and their results never go into the repository; findings are written down without the content of the pages.

## Levels

| Level | Runs | Covers |
|---|---|---|
| A. Gate | JVM, CI | geometry, colour, PDF structure, draft, export logic |
| B. PDF tools | JVM, skipped without `qpdf` / `pdfinfo` | the PDF is valid for other programs |
| C. Device tests | API 35 emulator or phone | decoding, rendering, export, UI controls |
| D. Real pages | device, own photos | colour model, paper neutrality, proportions |
| E. App walkthrough | device, by hand or `adb` | import, outline, preview, reorder, restart, export |
| F. Phone only | the owner's phone | camera app, time, memory, flight mode, printed page next to the result |

An emulator without hardware acceleration can run C to E. Its times say nothing about a phone.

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
| B1 | `qpdf --check` and `pdfinfo` on a generated three-page file | no error or warning, 3 pages, right sizes |
| B2 | the same on the PDF of the real pages | as B1, images unchanged |
| C1 | all device tests | pass |
| C2 | 12 megapixel photo and rotated 50 megapixel photo | right content and size, no out-of-memory error; time and peak memory are reported |
| D1 | blank paper in the result, measured in at least three places of the page | channels at most 0.03 apart |
| D2 | brightness of blank paper outside glare and the fold | 0.90 to 1.0 |
| D3 | printed photos | at most 2 percentage points more clipped pixels than the uncorrected rendering |
| D4 | pages without paper | model `NONE`, or not visibly changed |
| D5 | two pages from one photo | two separate results |
| E1 | import several photos, set an outline, turn, preview, switch correction off | preview follows each change |
| E2 | move, delete, `adb shell am kill`, restart | the scan is the same |
| E3 | export, open the PDF | all pages, right order |
| F1 | A4 page on the phone | below 5 s; no memory exit reason |
| F2 | at least 10 pages in flight mode, camera app included | D1 to D5 and E1 to E3 pass |

Curved lines near the fold and glare are known limits of this version and are not failures.
