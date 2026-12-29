## 1. Text model and PDF
- [x] 1.1 Add the `text` model; unit tests
- [x] 1.2 Invisible text layer in `PdfWriter` with glyphless font and `NOTICE`; unit tests for structure and offsets, `qpdf --check` and `pdftotext` with German text (skipped without the tools)
## 2. Recognition
- [x] 2.1 `OcrEngine` and ML Kit implementation; manifest removals and a test for the merged manifest; device test on a rendered page with known words
- [x] 2.2 Export uses it; unit tests for success, empty page and failure; message in English and German
## 3. Docs
- [x] 3.1 README, CLAUDE.md, `docs/architecture.md`, `docs/test-plan.md`; full gate and `assembleRelease`
