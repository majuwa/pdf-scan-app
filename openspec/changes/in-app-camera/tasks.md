## 1. Basis
- [x] 1.1 CameraX in `libs.versions.toml` and `app/build.gradle.kts`; manifest with permission and optional features; `MergedManifestTest`: exact permission set, optional features, only the disabled CameraX service, still nothing of `datatransport`
- [x] 1.2 Check the release build: `assembleRelease`, the CI step for the ML Kit registrars, 16 KB alignment of the CameraX libraries (`zipalign -c -P 16 -v 4`); note the APK size
## 2. Frame checks (JVM)
- [x] 2.1 `LumaFrame`, `FrameThresholds`, `FrameCheck`, `tiltDegrees`; tests: spot, large spot, even bright page, overexposed picture, spot outside the middle, sharp and blurred print, low-contrast print, empty page, tilt at 0, 20 and 80 degrees and for a zero vector
- [x] 2.2 `HintFilter`; tests: order, two checks to appear and to disappear, alternating frames show nothing
## 3. Capture
- [x] 3.1 `ScanViewModel.shoot` with shared result handling and timeout, its logic in a function without Android types; tests: success, failure, timeout, second press, screen left meanwhile, cancelled caller frees the lock
- [x] 3.2 `ScanSession.capture` treats `SecurityException` like a missing camera app; test in `CaptureTest`
- [x] 3.3 `camera` package: `CameraSession`, `FrameReader`, `TiltSensor`; JVM test for the Y plane copy with a row stride larger than the width (copy function on `ByteBuffer`)
## 4. Screen
- [x] 4.1 `CameraAccess`, permission request, settings and camera app intents in `MainActivity`; the rule for the next access state as a pure function with tests
- [x] 4.2 `CameraScreen` and `CameraAccessNeeded`; English and German texts; TalkBack labels; device tests for both refused states and, where the device has a back camera (else skipped), one photo that becomes a page. Grant with `uiAutomation.grantRuntimePermission`; never revoke in a test, that ends the process
## 5. Finish
- [x] 5.1 `CLAUDE.md` (packages, privacy), `README.md` (features, limits, privacy), `docs/architecture.md` (package, rule about `CAMERA`, camera section), `docs/roadmap.md`, `docs/test-plan.md` (B4 and phone checks CAM1 to CAM5 for the hints, refused permission, rotation, camera app, a call during capture)
- [x] 5.2 Full gate, `koverVerifyDebug`, `assembleRelease`, `openspec validate in-app-camera --strict`
- [ ] 5.3 `connectedDebugAndroidTest` (the device tests compile; they were not run)
- [ ] 5.4 Phone checks CAM1 to CAM5
