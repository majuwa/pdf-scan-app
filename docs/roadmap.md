# Roadmap

Each entry becomes its own OpenSpec change. The order can change after the spikes. Sources and figures are in `research.md`; measured findings are in `scan-restoration-brief.md`.

## Changes

1. **`capture-to-pdf`** (built and archived; checks on a phone skipped): photos, manual outline, page format, colour correction, PDF. Offline.
2. **`page-shape`** (built): suggested outline, curved top and bottom edges flattened with a Coons patch, handles, split double pages; own code without OpenCV. Spikes A and B (quality on real pages) are still open.
3. **PDF import**: take the embedded images at native resolution, render the page only as a fallback.
4. **`searchable-pdf`** (built): on-device ML Kit OCR behind an interface, invisible text layer. Spike C (comparison with other engines on real pages) is still open.
5. **`glare-report`** (built): glare mask on the original pixels, mild sheen lowered on request, review report with glare areas and uncertain words. Thresholds are untuned; spike D is still open.
6. **LLM reading through OpenRouter**: own key, consent before the first upload, crops only, two different runs, escalation, everything uncertain goes to the report. Needs spike E.
7. **In-app camera and multi-shot merge**: CameraX, live hints for glare, blur and tilt, combine shots with different light positions.
8. **Optional**: inpainting for background only, rebuild mode with retyped text, scan library.

Change 3 is independent and can move forward if existing scans matter more than new photos.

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
- **Privacy setting for LLM calls**: is zero data retention required? According to `research.md`, Opus then drops out as the last step of the escalation.
- **Key entry**: paste a key, or sign in through OpenRouter (PKCE).
- **Format per page**: today one format applies to the whole scan. A per-page choice needs only an optional field in the draft and UI.
