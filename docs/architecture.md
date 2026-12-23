# Architecture

Status: planned in OpenSpec change `capture-to-pdf`. `imaging` and `pdf` are built, the rest is not. The reasons are in that change's `design.md`.

## Layout

One Gradle module, `:app`. Packages below `de.majuwa.android.pdfscan`:

| Package | Task | Android imports |
|---|---|---|
| `imaging` | outline, page formats, mapping, resampling, paper white | no |
| `pdf` | streaming PDF writer | no |
| `draft` | current scan: pages, settings, storage | no |
| `render` | decode photo, render page, encode JPEG, export | yes |
| `ui` | theme, page list, page editor, `ViewModel` | yes |

`imaging`, `pdf` and `draft` do not depend on other packages, except that `draft` uses the value types from `imaging`. They are tested with plain JVM tests. A separate module is worth it only when a second app or a command line tool needs this code.

## Pipeline

```text
camera app / photo picker
  -> photo file in private storage (never changed)  + settings (outline, turn, correction)
  -> decode only the outline's region, sRGB, at most 24 MP
     (orientation is applied to coordinates, not pixels)
  -> PageMap: output page -> photo          (4 corners now, curved later)
  -> resample in bands to the page format   (at most 300 dpi and 12 MP, no upscaling)
  -> paper white: curved / plane / uniform / none
  -> JPEG -> PDF writer -> file chosen by the user
```

Preview and export use the same renderer at different sizes. The paper white always comes from its own small rendering, so both get the same colours.

## Rules

- The original photo is the only source. Results are always rendered again from it.
- Outline points are fractions (0..1) of the upright photo.
- One page is rendered at a time, to limit memory. Waiting for the turn has a time limit.
- No `ImageDecoder` for photos: it allocates a second full bitmap when it scales, crops or rotates.
- Photo files are cleaned up only after the draft was loaded successfully. An unreadable draft is never overwritten or cleaned up until the user confirms a new scan.
- The app does not declare the `CAMERA` permission. Otherwise the camera intent fails until it is granted.

## Planned extension points

| Feature | Where |
|---|---|
| Edge detection | sets the outline |
| Dewarping | another `PageMap` |
| PDF import | another source of photo files |
| Glare mask | original photo plus the same `PageMap` |
| OCR | reads the rendered page, adds invisible text in the PDF writer |
| OpenRouter | crops of rendered pages; the app must work without a key |
