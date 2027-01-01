## 1. Fill
- [x] 1.1 `BackgroundFill.candidates`; tests on generated pages: spot in a gradient qualifies; an edge, an object in the surroundings, a thin line, faint letters, a dot, a white box, a patch that is not washed out, uneven surroundings, the page border, a large spot, other glare and a page that cannot be judged do not
- [x] 1.2 `FillPatch.apply`; tests: close to the true gradient, only pixels of the area change, same result in bands and in one piece, dark pixels stay
- [x] 1.3 `awayFromText`; tests: between two lines, beside and below words, inside a block, words of only one of the two texts, page without text
## 2. App
- [x] 2.1 `Page.fillBackground`, draft version 6, `PageReading.fill`; tests: older drafts and readings load, the render key is unchanged, a reading is renewed only with the switch on
- [x] 2.2 `PageFinisher`: fill, then retype; `PdfExporter.finish`, also in an export without text; tests of the exporter and the report on the JVM. `PageFinisher` itself needs a `Bitmap` and has no JVM test
- [x] 2.3 `crops` renders with `PageRenderer`, which never fills; by construction, no separate test
- [x] 2.4 Switch, preview line, comparison, report sentence; English and German; report tests
- [x] 2.5 Device test `FillDeviceTest` written and compiled
- [ ] 2.6 Run the device tests and try real glossy pages
## 3. Finish
- [x] 3.1 README, CLAUDE.md, `docs/architecture.md`, `docs/roadmap.md`, `docs/test-plan.md`
- [x] 3.2 Full gate and `assembleRelease`
