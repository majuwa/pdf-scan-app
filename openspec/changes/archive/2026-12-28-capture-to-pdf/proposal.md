# Proposal

## Why

The app is an empty skeleton. The manual restoration (`docs/scan-restoration-brief.md`) showed that a forced page format plus a colour correction from the paper white already gives most of the visible gain. This change turns that into a small app that is useful on a phone from day one, and gives later work (dewarping, OCR, glare, LLM) a tested base.

## What Changes

- Take page photos with the phone's camera app, and add existing photos with the system photo picker.
- Set the page outline by hand with four draggable corners; turn a page in 90° steps.
- Straighten each page to a chosen page format (A4, A5, US Letter or a custom size in mm).
- Correct colour cast and uneven light automatically from the paper white. Fall back to simpler corrections when a page shows little paper, and to none without paper, and say what was done. The user can switch it off per page.
- Reorder and delete pages. The current scan survives an app restart.
- Export all pages as one PDF to a location the user chooses.
- Everything runs on the device. The app requests no permission. UI in English and German.

### Out of scope

Each of these is in `docs/roadmap.md`:

- Automatic page outline detection
- Curved pages (dewarping), and splitting a double page into two
- An in-app camera with live hints, and merging several shots of one page
- PDF import
- OCR, invisible text layer, searchable PDF
- Glare detection and repair
- LLM reading through OpenRouter, API key handling, review report
- Several saved scans, a scan library, drag-and-drop reordering, sharing directly to other apps
- Finishing steps such as sharpening, denoising and saturation

## Capabilities

### New Capabilities

- `page-input`: getting page photos into the current scan from the camera or from existing photos.
- `page-geometry`: page outline, rotation, page format and straightening.
- `colour-correction`: removing colour cast and uneven light by using the paper white.
- `scan-draft`: the current scan as an ordered list of pages, and how it is kept between app starts.
- `pdf-export`: writing the pages to a PDF at a location chosen by the user.
- `app-platform`: rules for the whole app: on-device processing, permissions, languages.

### Modified Capabilities

None.

## Impact

- Code: new packages in `:app`; `MainActivity` hosts the new UI. The manifest gets a `FileProvider` for the camera app.
- New runtime dependencies: `kotlinx-serialization-json` with its compiler plugin, and `androidx.exifinterface` for the photo orientation. No OpenCV, CameraX, navigation, DI, database or image-loading library (reasons in `design.md`).
- New test-only dependencies: `androidx.test.ext:junit` and `androidx.test:runner`.
- Docs: `README.md`, `CLAUDE.md`, `docs/architecture.md`.
