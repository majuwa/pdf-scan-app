# Roadmap

Each entry becomes its own OpenSpec change. The order can change after the spikes. Sources and figures are in `research.md`; measured findings are in `scan-restoration-brief.md`.

## Changes

1. **`capture-to-pdf`** (built and archived; checks on a phone skipped): photos, manual outline, page format, colour correction, PDF. Offline.
2. **`page-shape`** (built and archived): suggested outline, curved top and bottom edges flattened with a Coons patch, handles, split double pages; own code without OpenCV. Spikes A and B (quality on real pages) are still open.
3. **PDF import** (left out on the owner's decision, 2026-12-29): take the embedded images at native resolution, render the page only as a fallback.
4. **`searchable-pdf`** (built and archived): on-device ML Kit OCR behind an interface, invisible text layer. Spike C (comparison with other engines on real pages) is still open.
5. **`glare-report`** (built and archived): glare mask on the original pixels, mild sheen lowered on request, review report with glare areas and uncertain words. Thresholds are untuned; spike D is still open.
6. **`llm-reading`** (built and archived, not run against the real service): own key, consent before the first upload, crops only, two different runs, escalation, everything uncertain goes to the report. Spike E is still open.
7. **In-app camera and multi-shot merge**: two changes. `in-app-camera` (built, not tried on a phone, hints untuned): CameraX, live hints for glare, blur and tilt. `multi-shot-merge` (built, not tried on real pages or a phone, thresholds untuned): up to three shots with different light, merged only where the alignment is verified.
8. **Optional**: scan library (`scan-library`, built, not run on a device); rebuild mode with retyped text (`rebuild-mode`, built, behind a switch per page, not run on a device or real pages, thresholds untuned); glare filled on plain background (`background-fill`, built, behind a switch per page, not run on a device or real pages, thresholds untuned).

Change 3 is independent and can be taken up later if existing scans are to be processed.

## Spikes

A test set of 20-30 real pages comes first. About 10 of them are already needed during `capture-to-pdf` (task 5.4). It stays in `testdata/`, which git ignores.

| | Question | Decides |
|---|---|---|
| A | How often are page edges found on real pages? OpenCV or own code? | change 2 |
| B | Coons patch, UVDoc or both? Line straightness, OCR errors, time on a phone | change 2 |
| C | German OCR: ML Kit, PP-OCR or Tesseract? Umlauts, hyphens, columns | change 4 |
| D | How reliable is a glare mask on glossy paper? | change 5 |
| E | OpenRouter: real cost and time; do images, structured output and zero data retention work together? | change 6 |

## Open decisions

- **Distribution**: Play Store, F-Droid or private only? F-Droid rules out ML Kit.
- **Licence** of this repository. FairScan code (GPL-3.0) can only be used if the app is GPL. MakeACopy code (Apache-2.0) needs attribution.
- **Key entry**: a key is pasted; sign-in through OpenRouter (PKCE) could follow.
- **Format per page**: today one format applies to the whole scan. A per-page choice needs only an optional field in the draft and UI.
