## Why
A photographed page keeps paper texture, shadows and soft letters. Retyped text on white is sharper and smaller. The price is that a wrongly recognised word becomes visible page content.

## What Changes
- A switch "Retype text" per page, off by default. The page image stays the default.
- When on: white page, text that was recognised with certainty is set as vector text at its place, everything else stays a cut-out of the page image: pictures, tinted boxes, uncertain words, whatever was not recognised.
- The switch lives in the result view, so the user sees the page first. The preview can mark retyped words, show the original and zoom. A tap on a word puts its original picture back.
- A page that cannot be retyped safely stays the page image, with the reason.

Out of scope: editing words, bold and italic, matching the printed typeface, retyping tables or text on pictures, vector graphics, reflowing text.

## Capabilities
### New Capabilities
- `rebuild-mode`: pages with retyped text.
### Modified Capabilities
- `review-report`: names the pages with retyped text.

## Impact
One bundled font: Noto Sans Regular, 431,364 bytes (223 kB gzipped), SIL OFL 1.1. No library. New package `rebuild`. `PdfWriter` can embed a subset of a TrueType font.
