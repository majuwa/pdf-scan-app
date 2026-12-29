## 1. Font and PDF
- [x] 1.1 Add font and licence from the pinned addresses, check both hashes, `NOTICE`; test: the resource has the hash of `design.md`
- [x] 1.2 `TrueTypeFont`: glyph, advance, bounds, `measure`; tests: "Ä" is glyph 134 with advance 639, "€" is 538 with 572, "a" is 68 with 561; "→", U+00AD and control characters are refused; NFD input equals NFC
- [x] 1.3 `subset`; tests: components of "Ä" are in it, unused glyphs are empty, table checksums and `checkSumAdjustment` are right, reading the subset again gives the same metrics
- [x] 1.4 Visible text in `PdfWriter`; tests: `qpdf --check`, `pdftotext` returns mixed visible and invisible words once and in order, `pdftotext -bbox` within 1 pt, `pdffonts` shows embedded, subset and Unicode map; `pdftoppm` draws ink where a visible word stands and none where an invisible one stands (skipped without the tools); a file without retyped pages is byte for byte as before
## 2. Plan
- [x] 2.1 `Corrected.listed`; tests: parallel to the text; model-only words are listed
- [x] 2.2 Cleaning of boxes, sizes, baselines, colour; tests on generated pages where letters are rectangles from the font's own bounds: size, baseline with descenders and with a slanted line, stretch, coloured heading
- [x] 2.3 Tiles, pictures and fallbacks; tests: photo with a bright sky at its edge keeps every pixel, unrecognised line stays, tinted box, underlined word, table line, glare spot on white paper stays, uncertain word between certain ones, word with a missing letter fails by width, words next to a photo, no paper white, 60% limit
- [x] 2.4 Property test over generated pages: every ink pixel that is painted white lies in the cleaned box of an accepted word
## 3. App
- [x] 3.1 `Page.rebuild`, `rebuildKey`, `keep`, version raised; tests: each setting that changes the picture ends the approval, split pages, older drafts load
- [x] 3.2 `PageFinisher` and `PdfExporter`; tests: null keeps the present path, unreadable text gives the known question, an export without text has no visible text, cancel removes the file
- [x] 3.3 Preview with zoom, marks, original, tap and word list; export question; English and German; TalkBack
- [x] 3.4 Report note with tests
- [ ] 3.5 Device tests: a drawn German page goes through ML Kit, plan, PDF and `PdfRenderer`; the drawn preview and the rendered PDF agree at word positions within 2 pixels at 150 dpi; the bitmap is recycled on success, failure and cancel (written as `RetypeDeviceTest` and compiled, not run; recycling is not tested)
## 4. Finish
- [x] 4.1 README with limits, CLAUDE.md, `docs/architecture.md`, `docs/roadmap.md`, `docs/test-plan.md`: rows for real pages (every retyped word compared with print, nothing missing against the page image)
- [x] 4.2 Full gate and `assembleRelease`; the font is in the release APK
