# PdfScan

Android app that turns camera photos or imported scans of magazine and book pages into a clean,
searchable PDF. Background and measured findings: `docs/scan-restoration-brief.md`.

## Before a change is done
- `./gradlew spotlessCheck detekt lintDebug testDebugUnitTest` passes with zero issues (no baseline).
- Do not suppress warnings or disable tests without asking first.
- Update `README.md`, `CLAUDE.md` and `docs/` when behaviour or architecture changes.

## Device tests
`./gradlew connectedDebugAndroidTest` with an emulator (API 35 or later) or a phone; CI runs it on API 35 and 37. Run it after changes in
`render`. It uninstalls the app, and with it all scans.

## Packages
Below `de.majuwa.android.pdfscan`, see `docs/architecture.md`:
- `imaging`, `pdf`, `rebuild`, `fill`, `draft`, `text`, `llm`: plain Kotlin without Android imports, tested on the JVM.
- `camera`: the CameraX session, the reader of the preview frames and the tilt sensor. The rules for the live hints are in `imaging`.
- `render`: decoding, rendering, text recognition (ML Kit), export. `ui`: Compose screens and the `ViewModel`.
- `settings`: model settings and the API key (Android Keystore).

## Retyped text
- No printed content may silently disappear: in doubt the original picture stays. A change to a limit in `RebuildThresholds` or to the planner raises `REBUILD_VERSION`.

## Filled background
- Never cover or invent content: in doubt a glare spot stays. A change to a limit in `FillThresholds` or to the search raises `FILL_VERSION`. Recognition, glare detection and uploads never see a filled page.

## Code
- Kotlin, Jetpack Compose, Material 3, coroutines. Package `de.majuwa.android.pdfscan`.
- No hardcoded UI strings.
- Before adding a dependency, check whether the Android SDK or an existing library covers it.
- Locks and waits get a timeout where possible.
- For every bug, think about which test would have caught it.

## Data
- Never commit test scans, PDFs or API keys (`testdata/` is ignored).

## Privacy
- The only Android permissions are `INTERNET` and `CAMERA`. `CAMERA` is asked for only when the user opens the camera; everything else works without it.
- The only network permission in the merged manifest is `INTERNET`, for AI reading. Nothing is sent without the user's key, consent and an explicit start. Nothing of ML Kit's `datatransport` usage reporting may be in it. Check `MergedManifestTest` after adding a library.

## LLM access
- LLM calls go through OpenRouter with the user's own key, not the Anthropic API directly.
- The app must also work without a key (on-device OCR only).

## Process
- Changes go through OpenSpec (`openspec/`). Conventional commit messages.
