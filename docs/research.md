# Android page-restoration scanner: technical research

Date of research: 2026-12-23. LLM access is through OpenRouter with a user-supplied key.

Marking: **[V]** read in a source or measured here. **[I]** inference or recommendation. **[?]** not found or not checked.

## 1. Capture: ML Kit Document Scanner vs CameraX

ML Kit Document Scanner
- [V] Version 16.0.0, generally available since 29 Sep 2025. No newer version in the Maven metadata.
- [V] Scanner logic, models and UI are delivered by Google Play services. Needs API 21+ and 1.7 GB RAM; app size about +300 KB.
- [V] Options: page limit, gallery import on/off, JPEG and/or PDF result, scanner mode (BASE, BASE_WITH_FILTER, FULL). FULL adds image cleaning and automatically gains new features when Play services updates.
- [V] The guide mentions neither curved pages nor output resolution. The UI is Google's own; only the options above are configurable.
- [I] Unsuitable as the main path: no raw frame, no page contour, no control over resolution or cleaning, no multi-shot, and behaviour can change without an app release. It could be an optional quick mode for flat pages.

CameraX
- [V] 1.7.0 stable (18 Nov 2026). minSdk 23 since 1.5. The Compose viewfinder is stable in 1.7.0.
- [V] RAW/DNG capture since 1.5 where the device supports it. Ultra-high-resolution sensor capture only arrives in 1.8.0-alpha01.
- [V] The release-note portion read (100k of 363k characters) shows no burst or bracketing API; Camera2Interop is the route for manual capture settings.
- [I] Use ImageCapture in maximum-quality mode, flash off, with live hints for glare, blur and tilt.
- [I] Import photos through the system photo picker and SAF, decode the original stream, honour EXIF orientation.

Sources: https://developers.google.com/ml-kit/vision/doc-scanner/android , https://developers.google.com/android/reference/com/google/mlkit/vision/documentscanner/GmsDocumentScannerOptions , https://developers.google.com/ml-kit/release-notes , https://developer.android.com/jetpack/androidx/releases/camera

## 2. Page detection and dewarping

### Runtimes (AARs downloaded; ELF LOAD alignment read directly)

| Library | Version | arm64 .so raw / zipped | 16 KB LOAD alignment | minSdk | Licence |
|---|---|---|---|---|---|
| org.opencv:opencv | 5.1.0 (Nov 2026) | 32.7 / 12.1 MB | OK | 21 | Apache-2.0 |
| org.opencv:opencv | 4.14.0 | 24.7 / 9.8 MB | OK | 21 | Apache-2.0 |
| onnxruntime-android | 1.32.0 | 36.3 / 13.7 MB | OK | 24 | MIT |
| LiteRT | 2.5.0 | 6.2 / 2.6 MB | OK | 24 | Apache-2.0 |
| Tesseract4Android | 4.9.0 | about 7.6 / 3.2 MB total | OK | 21 | Apache-2.0 |
| ML Kit text-recognition-bundled-common | 17.0.0 (used by 16.0.1) | 11.1 / 4.4 MB | OK | 21 | Google terms |

- [V] ML Kit's older 16.0.0 common artifact is NOT aligned; do not pin it.
- [V] Only LOAD alignment was checked, not RELRO. Recheck the final APK.
- [V] Google Play: apps targeting API 35+ must support 16 KB pages; from 1 Feb 2027 non-compliant updates cannot be released.
- [V] OpenCV 5 moves Java packages (calib3d split into geometry/calib/stereo; features2d renamed features; some imgproc geometry moved). `inpaint` is still in the photo module.

### Dewarping models

| Model | Licence | Size | Verdict |
|---|---|---|---|
| UVDoc (original) | MIT | 32 MB checkpoint | usable |
| PaddlePaddle/UVDoc_grid_v1_onnx | Apache-2.0 | 31.7 MB | best packaged; same weights, returns only a grid |
| DocTr, DocScanner | custom, non-commercial only | - | avoid |
| DocGeoNet | non-standard licence, text not read | - | avoid |
| DvD | AGPL-3.0 | - | avoid |
| DocRes | MIT | not checked | heavier restoration research model [I] |
| klopstack/uvdoc-onnx | MIT | 214 KB | broken as published: file points at external weights that are not in the repo |

### Spike run here (Mac CPU, OpenCV DNN 5.1.0; not a phone)
- [V] UVDoc_grid_v1_onnx loads in OpenCV DNN, so ONNX Runtime is not strictly needed with OpenCV 5. Input 488x712, output grid 1x2x45x31, about 90-100 ms per run.
- [V] The same model FAILS in OpenCV 4.14.0 DNN (assertion in padding_layer.cpp). With OpenCV 4, ONNX Runtime or LiteRT is needed for UVDoc.
- [V] On one synthetic, uncropped, cylindrically curved test page viewed by eye it removed most of the curvature, but lines stayed visibly wavy, the borders were uneven, and the top edge was clipped.
- [?] No real photo, spine-fold page or phone was tested. OCR before/after could not be measured (local tesseract binary would not run).

### Conclusion [I]
- Primary: geometric Coons patch from four traced page edges, with a text-line-based correction later. It uses the known page format and gives straight edges.
- Fallback: UVDoc when edges are missing. Always offer manual corner and edge handles.
- Apply the map to the full-resolution image in strips to limit memory.

Sources: https://github.com/tanguymagne/UVDoc , https://huggingface.co/PaddlePaddle/UVDoc_grid_v1_onnx , https://github.com/fh2019ustc/DocTr , https://github.com/fh2019ustc/DocScanner , https://github.com/hanquansanren/DvD , https://github.com/klopstack/uvdoc-onnx , https://developer.android.com/guide/practices/page-sizes , https://github.com/opencv/opencv/wiki/OpenCV-4-to-5-migration

## 3. Colour, glare, multi-frame

- [I] Flat-field: estimate paper white per block, ignore photo areas, interpolate, divide. Risk: large pictures and coloured page backgrounds are not paper.
- [V] MakeACopy (`Enhance.java`, Apache-2.0) does block-wise paper whitening. FairScan (`WhiteBalance.kt`, GPL-3.0) does global white balance from the brightest pixels.
- [I] Glare mask: near-saturated, low chroma, low local texture, brighter than the local paper estimate. Compute it on the ORIGINAL pixels before colour correction, then warp the mask with the page. White paper and glare look alike, so expect false positives.
- [V] SHDocs (NeurIPS 2024): glare worsens OCR. Of the removal models tested, MIMO-UNetPlus was best on OCR, TSHRNet only marginally above baseline, and the others were worse than no processing. Repo licence MIT.
- [I] So do not use single-image removal ahead of OCR. Mask, report, ask for another shot.
- [I] Multi-shot merge: dewarp each shot, align by features plus local refinement, take unmasked pixels per region, blend. Only works if the glare moves between shots. No ready open-source document implementation was found [?].
- [V] LaMa ONNX is about 208 MB (Apache-2.0): too big to bundle. OpenCV `inpaint` is built in.
- [I] Inpainting must never invent text: restrict it to background, mark it in the report.

Sources: https://proceedings.neurips.cc/paper_files/paper/2024/file/af9199ef7d5ff267451a667170124c04-Paper-Datasets_and_Benchmarks_Track.pdf , https://github.com/JovinLeong/SHDocs , https://huggingface.co/Carve/LaMa-ONNX

## 4. On-device OCR

| | ML Kit v2 | Tesseract4Android | PaddleOCR (PP-OCR) |
|---|---|---|---|
| Version | bundled 16.0.1 / Play services 19.0.2 (Oct 2026) | 4.9.0 (Jun 2025) | v3.8.0 (Dec 2026) |
| Integration | trivial | easy, needs language data | own pre/post-processing |
| Size | about 4 MB per script and ABI / 260 KB | about 3 MB + language data | det 4.8 MB + Latin rec 8.0 MB (ONNX) |
| Boxes | block, line, word, symbol | word level [I] | line; words must be derived [I] |
| Confidence | attribute exists | word level [I] | line level [I] |
| German | Latin script | dedicated model [I] | Latin model; MakeACopy maps German to it |
| Open | no | Apache-2.0 | Apache-2.0 |

- [V] ML Kit recommends at least 16x16 px per character; above 24x24 gives no general gain.
- [V] PP-OCRv6 small claims 50 languages in one model, but its scores use an internal test set.
- [?] No German umlaut accuracy figures were found for any engine. Must be benchmarked.
- [I] Start with bundled ML Kit behind an `OcrEngine` interface. Switch to PP-OCR if F-Droid or fully open source matters.

Sources: https://developers.google.com/ml-kit/vision/text-recognition/v2/android , https://www.paddleocr.ai/main/en/version3.x/module_usage/text_recognition.html , https://github.com/adaptech-cz/Tesseract4Android

## 5. PDF

| Option | Read | Write | Licence and status |
|---|---|---|---|
| Platform PdfRenderer | render at any scale; `PdfPageImageObject.getBitmap()` | objects can be added from 36.1 | platform; image objects need 36.1 or S Extensions 18 |
| Platform PdfDocument | - | canvas drawing; no control over JPEG passthrough or invisible text mode [I] | platform |
| androidx.pdf | viewer, OCR provider | annotations, forms | 1.0.0-beta01; a viewer, not a generator |
| PdfBox-Android | embedded images, original JPEG streams | JPEG passthrough, invisible text | Apache-2.0; last release Jan 2023, last push Mar 2024 |
| iText Android 9.8.2 | yes | yes | AGPL or commercial |
| MuPDF 1.28.5 | yes | yes | AGPL or commercial [I, not read] |
| Own writer | - | small and controllable | yours |

- [V] FairScan ships PdfBox-Android with JPEGFactory plus Tesseract's glyphless font. It notes the whole document stays in memory until saved.
- [V] MakeACopy replaced libraries with its own streaming writer (`PdfWriter.java`, about 10 KB, Apache-2.0): one image XObject per page, invisible text, shared glyphless font.
- [I] Import with PdfBox-Android (raw stream when the filter is DCT; respect rotation, colour space and masks), fall back to PdfRenderer at a scale matching the image's native pixels. PDF pages with several images or tiles also need the fallback.
- [I] Write with an own streaming writer modelled on MakeACopy. Validate with external tools (qpdf, pdftotext).

Sources: https://developer.android.com/reference/android/graphics/pdf/PdfRenderer.Page , https://developer.android.com/reference/android/graphics/pdf/component/PdfPageImageObject , https://developer.android.com/jetpack/androidx/releases/pdf , https://github.com/TomRoush/PdfBox-Android , https://github.com/itext/itext-java

## 6. LLM through OpenRouter

### Endpoints
- [V] Base `https://openrouter.ai/api/v1`, header `Authorization: Bearer <key>`. Three formats: `/chat/completions`, `/responses` (now the documented default) and Anthropic-style `/messages`.
- [V] Image part, Chat: `{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,...","detail":"high"}}`. Responses: `{"type":"input_image","image_url":"data:...","detail":"high"}`.
- [V] PNG, JPEG, WebP, GIF. OpenRouter recommends text first, then images; system messages text only.
- [I] Use Chat Completions: per-block `cache_control` with TTL works there, but not in Responses.

### Image size and resizing
- [V] OpenRouter says the number of images varies per provider and model. No byte or pixel limit for Claude and no statement about resizing by OpenRouter was found. Status 413 exists for oversized payloads.
- [V] `detail` accepts auto, low, high, original; "original" drops to "high" where a provider has no such tier. Effect on Claude is not documented [?].
- [V] Anthropic's own limits: 8000x8000 px; 10 MB base64 per image (5 MB on Bedrock); above 20 images keep each side within 3000 px.
- [V] Claude 4.7+ models downscale anything over 2576 px long edge or 4784 visual tokens; tokens = ceil(w/28) x ceil(h/28).
- [V] Coordinates come back in the resized image's pixels; Anthropic calls them approximate, and warns about errors on images under 200 px.
- [I] Send crops at native resolution, below about 2000x1500 px and 3.5 MB raw. No server resize then happens, and every provider's limit is met. Take word boxes from local OCR, not from the model.

### Models and prices (live models API, 23 Dec 2026; USD per million tokens)

| Model ID | Input | Output | Cache read | Cache write |
|---|---|---|---|---|
| anthropic/claude-haiku-5.5 | 0.10 | 0.50 | 0.01 | 0.125 |
| anthropic/claude-sonnet-5.6 | 2.00 | 10.00 | 0.10 | 2.50 |
| anthropic/claude-opus-5.6 | 4.00 | 20.00 | 0.20 | 5.00 |

- [V] Same prices as Anthropic's list. `:batch` variants cost half. Haiku 5.5 is dearer above 100k prompt tokens (Anthropic's price page).
- [V] OpenRouter adds 5.5% (minimum $0.80) on card credit purchases; no markup on inference.
- [V] None of the three lists `temperature`. Reasoning is mandatory on Sonnet and Opus 5.6 and can be off on Haiku; default effort is medium.
- [V] Reasoning consumes `max_tokens`; if exhausted you get HTTP 200, `finish_reason: "length"` and empty content.

Cost estimate [I]: four 1000x600 crops per page (792 tokens each), 800 prompt tokens, 2200 output tokens including reasoning, two runs.

| Model | 4 crops, 2 runs | Whole page, 2 runs |
|---|---|---|
| Haiku 5.5 | $0.003 | $0.003 |
| Sonnet 5.6 | $0.060 | $0.068 |
| Opus 5.6 | $0.120 | $0.137 |

Output tokens dominate; the 2200 is a guess and must be measured. Images are cheap, so whole-page calls cost about as much as four crops; crops win on resolution and privacy.

### Two runs, alignment, escalation [I]
- Identical requests share errors, and temperature cannot be raised. Make runs differ: other crop margins or contrast, or Haiku against Sonnet.
- The prompt must allow an explicit "illegible" marker, and must ask for transcription without completion. Fluent guessing in glare is the main quality risk.
- Agreement between runs is not proof. Words under the glare mask stay flagged even when both runs agree.
- Escalate disagreements to Opus with a tighter crop, then to the user.

### Structured output
- [V] Chat: `response_format: {type:"json_schema", json_schema:{name, strict:true, schema}}`. Set `provider.require_parameters: true`.
- [V] Support is per endpoint. Today for Sonnet 5.6 and Haiku 5.5: Anthropic, Azure and Google list `structured_outputs`; Bedrock and Claude on AWS do not. For Opus 5.6 all four listed endpoints do.
- [V] Exact compliance is not guaranteed everywhere: validate in the app.

### Prompt caching
- [V] Claude needs explicit `cache_control` (`ephemeral`, 5 min default or `ttl: "1h"`). Minimum prefix 512 tokens on all three models. Writes cost 1.25x (1 h: 2x).
- [V] Sticky routing keeps the same provider; `session_id` pins it. Setting `provider.order` disables sticky routing.
- [I] Little benefit here: the shared prompt is short and image and output tokens dominate. Skip in the MVP.

### Routing and privacy
- [V] `provider` fields: `order`, `only`, `ignore`, `allow_fallbacks`, `require_parameters`, `data_collection: "deny"`, `zdr: true`, `max_price`.
- [V] OpenRouter does not store prompts unless the user opts in, with exceptions: CSAM screening, and Safety Retention endpoints. A small sample is categorised anonymously. Metadata is stored.
- [V] ZDR endpoints today: Google Vertex and Bedrock for Sonnet 5.6 and Haiku 5.5. **Opus 5.6 has none**; Anthropic requires 30-day retention for it.
- [V] ZDR plus structured output therefore leaves only Google Vertex for Sonnet 5.6 and Haiku 5.5.
- [V] `zdr: true` still follows the account's Safety Retention choice; self-serve accounts allow it by default.
- [V] EU in-region routing (`eu.openrouter.ai`) needs a Business or Enterprise plan.
- [I] Offer a "strict privacy" setting (zdr, deny, require_parameters; escalation then stays on Sonnet). Ask for consent before the first upload; send crops only.

### Errors and limits
- [V] 400, 401, 402 (credits), 403 (budget, guardrail, moderation), 408, 413, 422, 429, 502, 503 (no provider meets the routing rules), 524, 529.
- [V] Honour `Retry-After` on 429/503, else exponential backoff with jitter. A 402 is only retryable with `Retry-After` (in-flight budget).
- [V] Errors can also appear inside a 200 body: check `error` and `finish_reason`.
- [V] `GET /api/v1/key` returns usage, limit and remaining limit for the user's key: good for a "test key" button and cost display.
- [I] Make processing resumable per region: persist results, never pay twice.

### Key entry and OAuth PKCE
- [V] Flow: open `https://openrouter.ai/auth?callback_url=...&code_challenge=...&code_challenge_method=S256`, then POST code and verifier to `/api/v1/auth/keys`; the reply holds a user-owned API key. No client registration step is described.
- [V] Optional parameters prefill `key_label`, `limit` (USD), `expiration`, `state`. Codes are single-use and expire after 10 minutes.
- [V] Callback must be https or localhost/127.0.0.1 (any port). Custom schemes are not listed.
- [V] Without `callback_url`, the page shows a code for the user to paste into the app.
- [I] On Android: verified App Link on an own https domain is best; the show-a-code variant needs no domain and suits the MVP; a loopback server may be killed in the background.
- [V] OpenRouter says to store the key in the OS keychain on mobile. EncryptedSharedPreferences is deprecated (security-crypto 1.1.0).
- [I] Encrypt with an AES-GCM key from Android Keystore, store the ciphertext in DataStore, exclude it from backup, never log it.

### Calling from Kotlin
- [V] Official OpenRouter SDKs: TypeScript, Python, Go. No Kotlin or Java.
- [V] The Anthropic SDK works against base URL `https://openrouter.ai/api`; the Java SDK (3.27.0) needs Java 8+, uses Jackson and ships R8 rules. Its docs do not mention Android.
- [I] Use OkHttp 5.5.x with kotlinx.serialization: one endpoint, few types, small APK. Long read timeout (120 s+), requests from WorkManager.

Sources: https://openrouter.ai/docs/guides/overview/multimodal/image-understanding , https://openrouter.ai/docs/guides/best-practices/prompt-caching , https://openrouter.ai/docs/guides/features/structured-outputs , https://openrouter.ai/docs/guides/routing/provider-selection , https://openrouter.ai/docs/guides/features/zdr , https://openrouter.ai/docs/guides/privacy/data-collection , https://openrouter.ai/docs/guides/features/in-region-routing , https://openrouter.ai/docs/guides/overview/auth/oauth , https://openrouter.ai/docs/api_reference/limits , https://openrouter.ai/docs/api_reference/errors-and-debugging , https://openrouter.ai/docs/guides/best-practices/reasoning-tokens , https://openrouter.ai/docs/client-sdks/overview , https://openrouter.ai/docs/faq , https://openrouter.ai/openapi.json , https://openrouter.ai/api/v1/models , https://openrouter.ai/api/v1/endpoints/zdr , https://platform.claude.com/docs/en/build-with-claude/vision , https://platform.claude.com/docs/en/build-with-claude/vision-coordinates , https://platform.claude.com/docs/en/about-claude/pricing , https://platform.claude.com/docs/en/manage-claude/api-and-data-retention , https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences

## 7. Platform and versions (Maven metadata, 23 Dec 2026)

- [V] Play since 31 Aug 2026: new apps and updates must target API 36.
- [V] AGP 9.5.3 stable (max API 37, Gradle 9.6.0+, JDK 17+, NDK 28.2 default). 9.6.0 is at rc01. Gradle 9.9.4 is current.
- [V] Compose requires compileSdk 37 and AGP 9.2+.
- [V] Kotlin 2.5.0 is new (its release predates 2.5.20-Beta1); 2.4.21 is the prior stable line.
- [V] Compose BOM 2026.12.00, CameraX 1.7.0, WorkManager 2.12.0, DataStore 1.3.0, Room 2.8.5 (Room 3.0.3 also stable), OkHttp 5.5.1, KSP 2.3.16, Hilt 2.61.
- [V] activity-compose 1.14, lifecycle 2.12 and navigation3 1.3 are pre-release; use the last stable versions.
- [I] compileSdk 37, targetSdk 36, minSdk 29. Kotlin 2.4.21 unless all compiler plugins are confirmed on 2.5.0.

Sources: https://developer.android.com/google/play/requirements/target-sdk , https://developer.android.com/build/releases/gradle-plugin , https://dl.google.com/dl/android/maven2/ , https://repo1.maven.org/maven2/

## 8. Comparable open-source apps

| App | Licence | Stack | Useful |
|---|---|---|---|
| MakeACopy 4.11.1 (18 Dec 2026) | Apache-2.0 | Java, NCNN, PP-OCRv5/v6, own PDF writer | **curved-page dewarp**, paper whitening, streaming PDF writer, OCR review with word editing, PP-OCRv6 as second reader for unsure lines |
| FairScan 2.5.0 (26 Nov 2026) | GPL-3.0 | Kotlin, Compose, CameraX, LiteRT, OpenCV, Tesseract, PdfBox | architecture, paper-format estimation, public dataset, evaluation module |
| OSS Document Scanner | MIT | NativeScript/Svelte | UI ideas only |

- [V] MakeACopy's `DewarpModel` has four corners, a Bezier curve on top and bottom edges, optional traced edge profiles and a depth parameter. Sides stay straight, so it is a cylinder model, a subset of a Coons patch.
- [I] MakeACopy code may be adapted with licence and attribution. Do not copy FairScan code unless the app becomes GPL.
- [V] A keyword search of the three READMEs found no mention of glare or LLM use. [I] That is probably the distinguishing feature; their source was not searched exhaustively.

Sources: https://github.com/egdels/makeacopy , https://github.com/pynicolas/FairScan , https://github.com/ossappscollective/OSS-DocumentScanner

## 9. Risks, spikes, recommendation

### Risks [I]
1. Page edges are hard to trace: white page on white table, neighbouring page at the spine, cropped photos.
2. Text compressed in the fold has lost pixels; dewarping cannot restore it.
3. Plausible but wrong LLM text in destroyed areas.
4. Memory: a 50 MP ARGB bitmap is about 200 MB. Process in strips, one page at a time.
5. PdfBox-Android is barely maintained; keep it behind an interface.
6. Copyright and privacy of uploaded pages; a model may also refuse long verbatim text.
7. Model IDs, prices and routing change: fetch from the models API, keep IDs configurable.

### Spikes before fixing the design
1. Dewarping on 20-30 real pages: Coons vs UVDoc vs both. Measure line straightness and OCR error.
2. German OCR: ML Kit vs PP-OCR Latin vs Tesseract on the same pages; umlauts, hyphenation, columns, confidence.
3. Glare mask precision and recall on glossy pages.
4. OpenRouter: real tokens, latency and cost; whether structured output, ZDR and images work together; error correlation of two runs; whether crops arrive unresized.
5. PDF round trip: native image extraction, invisible text selection in several viewers.
6. Peak memory and time on a mid-range phone.

### Stack
Kotlin, Compose, CameraX 1.7.0, OpenCV 5.1.0 (its DNN ran the UVDoc grid model on desktop, 4.14.0 failed; one native library instead of two; confirm on Android), bundled ML Kit OCR behind an interface, PdfBox-Android for import, own PDF writer, OkHttp + kotlinx.serialization to OpenRouter, Room, WorkManager, Keystore. Put the image pipeline in its own module so it can be tested without a device where possible.

### Phases
- 0: spikes and a test set of real pages with ground-truth text.
- 1 (MVP): import photos and PDFs, camera capture, edge detection with manual handles, Coons dewarp, fixed page format, colour correction, on-device OCR, searchable PDF. Works offline.
- 2: glare mask, OpenRouter OCR for damaged regions, two runs and alignment, escalation, review report.
- 3: UVDoc fallback, multi-shot merge.
- 4: background inpainting, rebuild mode.

### Not verified
On-device speed of anything; German OCR accuracy; ML Kit scanner output resolution; OpenRouter image limits for Claude; UVDoc through OpenCV's Android/Java binding (tested only with desktop Python); training-data licences behind the UVDoc weights.
