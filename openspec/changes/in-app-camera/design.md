## Context
Today the camera app is started with `TakePicture`, and `ScanSession` tracks the pending file (`prepareCapture`, `captureFinished`, `abandonCapture`). That tracking is kept and used for both ways.

## Decisions

1. **Dependencies.** `camera-camera2`, `camera-lifecycle` and `camera-compose`, all 1.7.0, one version entry `camerax`. No `camera-view` (it brings appcompat, fragment and camera-video) and no `camera-mlkit-vision`.

2. **Manifest.** Add `<uses-permission android:name="android.permission.CAMERA"/>` and
   `<uses-feature android:name="android.hardware.camera" android:required="false"/>`, the same for `android.hardware.camera.autofocus`. Without them the permission would imply a required camera and hide the app on devices without one. Remove the comment "No CAMERA permission". `MergedManifestTest` compares the set of `android.permission.*` with exactly {INTERNET, CAMERA}, checks that both features are optional, that the only component with `androidx.camera` in its name is `MetadataHolderService` with `enabled=false`, and keeps the `datatransport` checks.

3. **Permission flow.** `enum class CameraAccess { GRANTED, DENIED, BLOCKED }`, a `StateFlow` in `ScanViewModel`, set by `MainActivity`:
   - `onResume`: `checkSelfPermission`; granted -> GRANTED; not granted and state GRANTED -> DENIED; otherwise unchanged. The first value is DENIED.
   - `ScanActions.openCamera(purpose)`: without `PackageManager.FEATURE_CAMERA` it reports `Message.NoCamera` and does nothing else. Otherwise it shows `Screen.Camera`, and without the permission it launches `RequestPermission` (registered with the activity).
   - Result refused: `shouldShowRequestPermissionRationale` true -> DENIED, false -> BLOCKED.
   DENIED shows an explanation and "Allow camera" (asks again). BLOCKED shows "Open app settings" (`ACTION_APPLICATION_DETAILS_SETTINGS`) instead. A dialog closed with back can also end in BLOCKED; settings work in that case too.
   Both also show "Open camera app" (decision 4) and "Add photos".
   Nothing is asked at app start or for any other function.

4. **Camera app as the second way.**
   - GRANTED: the camera screen has a text button "Camera app", which runs today's `TakePicture` flow unchanged.
   - Not granted: `TakePicture` must not be launched, because it throws `SecurityException`. "Open camera app" starts `MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA`, which returns no photo; the text says to add it with "Add photos". `ActivityNotFoundException` and `SecurityException` -> `Message.NoCamera`.
   - `ScanSession.capture` in `ui/Capture.kt` treats `SecurityException` like `ActivityNotFoundException`, because the permission can be withdrawn at any time. Use one private helper for both catch blocks: release first, then `captureFinished(false, name)`.

5. **Package `camera`** (Android imports allowed; the pixel rules stay in `imaging`):
   - `CameraSession(context)`: `surfaceRequest: StateFlow<SurfaceRequest?>`, `hint: StateFlow<CaptureHint?>`, `suspend fun run(owner: LifecycleOwner)`, `suspend fun shoot(file: File, rotation: Int)`.
   - `FrameReader : ImageAnalysis.Analyzer`: copies the Y plane into a reused `ByteArray`, honouring `rowStride` and `pixelStride`. Always closes the `ImageProxy` in `finally`.
   - `TiltSensor`: `callbackFlow` over `Sensor.TYPE_GRAVITY` with `SENSOR_DELAY_UI`; an empty flow when the sensor is missing. No permission is needed at that rate.

6. **Binding.** `run` works on the main thread:
   1. `withTimeoutOrNull(10.seconds) { ProcessCameraProvider.awaitInstance(context) }`; null or `InitializationException` -> `CameraUnavailableException` (own class).
   2. No `DEFAULT_BACK_CAMERA` -> the same exception.
   3. Bind Preview, ImageCapture and ImageAnalysis to the owner. This combination of streams is guaranteed on every camera level. `IllegalArgumentException` or `IllegalStateException` from binding -> try once without ImageAnalysis (no glare or blur hint), then the exception.
   4. `awaitCancellation()`; `finally` clears the analyzer, unbinds only the own use cases (another activity can have its own) and shuts the analysis executor down.
   An error of `cameraInfo.cameraState` (in use, disabled by policy, fatal) shows a text over the preview; it goes away when the state is open again.
   The screen calls it as `LaunchedEffect(session, lifecycleOwner) { session.run(lifecycleOwner) }`.

7. **Use cases.**
   - ImageCapture: `CAPTURE_MODE_MAXIMIZE_QUALITY`, `FLASH_MODE_OFF`, JPEG quality 95, `ResolutionSelector` with 4:3 (`RATIO_4_3_FALLBACK_AUTO_STRATEGY`) and `HIGHEST_AVAILABLE_STRATEGY`. The special high-resolution modes stay off: files of 50 MP and more are slow to decode, and a page is rendered at 300 dpi and 12 MP at most.
   - Preview: the same aspect ratio, shown with `CameraXViewfinder(contentScale = ContentScale.Fit, isTapToFocusEnabled = true)`, so the user sees everything that the photo will hold.
   - ImageAnalysis: `YUV_420_888`, about 1280x960, `STRATEGY_KEEP_ONLY_LATEST`, one own thread. A frame less than 250 ms after the last checked one is closed at once.
   - The capture rotation is read from the view's display when the shutter is pressed. CameraX writes it to EXIF, which `PhotoDecoder` already applies. No location is written.

8. **Taking the photo.** `ScanViewModel.shoot(take: suspend (File) -> Unit)` in `viewModelScope`:
   1. Ignored while `cameraBusy` is true. The flag is reset in `finally`.
   2. `session.prepareCapture(this)`; null -> stop.
   3. `withTimeoutOrNull(30.seconds) { take(file) }`; null or `ImageCaptureException` -> failed. Other exceptions are not swallowed.
   4. `session.captureFinished(success, file.name)`.
   5. Added -> open the editor and call `suggestOutline`, as today, but only if the screen is still the camera; a failure while the camera is still shown -> `Message.CaptureFailed`.
   `take` calls `ImageCapture.takePicture(OutputFileOptions.Builder(file).build())` (suspend extension in `ImageCaptureExt.kt`).
   CameraX cannot stop a photo that is being written. After a timeout a late file is not in the draft and is removed at the next load, like any other stray file.
   Leaving the screen or turning the phone closes the camera; the capture then fails, and `captureFinished(false)` removes the file. When the ViewModel is cleared, `abandonCapture` already covers it.
   Refactor `captureFinished(Boolean)` so that both ways share the handling of `CaptureResult`.

9. **Frame checks** in `imaging`, plain Kotlin: `LumaFrame(values: ByteArray, width, height)` and `FrameCheck.check(frame): FrameState(glare: Boolean, blurred: Boolean)`. All constants in `FrameThresholds`, marked untuned. Only the middle 80 % of width and height counts. Tiles of 16x16 pixels, one histogram of 256 bins per tile.
   - *Glare*: a tile is clipped when at least 60 % of its pixels are >= 250. Connected groups (`groups`) of at least 8 tiles count when the median clipped share of the tiles around them (`around`, radius 2) is <= 0.2, and all groups together cover at most 25 % of the checked area (more means an overexposed picture). Washed-out areas below clipping are not found; the report still judges the photo itself.
   - *Blur*: independent of the content, as the share of an edge that falls into one pixel. For every tile with contrast (95th minus 5th percentile) >= 64: the 98th percentile of |difference to the right or lower neighbour| divided by the contrast. A sharp edge gives 0.4 to 1, a blur of 3 pixels about 0.13. Blurred when at least 12 tiles have that contrast and their median is below 0.18. Fewer tiles: no statement.
   - *Tilt*: `tiltDegrees(x, y, z) = acos(|z| / length)`. Hint from 12 to 50 degrees. Above that the page probably hangs or stands, so there is no hint.

10. **One calm hint.** `HintFilter` (plain Kotlin, `imaging`): `CaptureHint { BLUR, GLARE, TILT }`, in this priority. Tilt comes last on purpose, because tilting is also a way out of glare. A hint appears after 2 checks in a row and disappears after 2 checks without it. Tilt is read when a frame is checked, or every 250 ms without analysis.
    Shown as a text on a solid surface over the preview, with an icon, not by colour alone, as a polite live region for TalkBack.

11. **Screen.** `Screen.Camera(val shotOf: String? = null)`; the argument is unused until `multi-shot-merge`. `ui/CameraScreen.kt`: viewfinder, hint, shutter (72 dp, content description, disabled while busy or before the camera is ready), back, "Camera app". The screen stays on while it is shown.
    The access part is a stateless composable `CameraAccessNeeded(access, onAllow, onSettings, onCameraApp, onAddPhotos)`, so that it can be tested without changing a permission.

12. **Coverage.** CameraX code cannot run on the JVM, so everything with a rule lives in `imaging` or takes a lambda. The kover floor of 50 % stays.

## Risks
- The hints are untuned and see a reduced preview: a good preview does not prove a sharp photo.
- If auto-rotate is locked, a page photographed sideways has to be turned by hand.
- CI emulators usually start without a back camera; those tests are skipped there.

## As built
Where the code differs from the decisions above:

- **Cameras (decisions 3 and 6).** Android Lint rejects a check for `FEATURE_CAMERA` alone, because some large devices have a camera on the front only. The activity checks `FEATURE_CAMERA_ANY`, and `CameraSession` binds the back camera, else the front one. `Message.NoCamera` therefore means that there is no camera at all.
- **Where the capture logic lives (decision 8).** `ScanViewModel` was close to detekt's limit, so the camera state (`access`, `busy`) and `shoot` are in `ui/CameraRun`, used as `viewModel.camera`. It has no Android types and is tested on the JVM. The editor opens only while the camera screen is shown; the outline is suggested either way.
- **Errors of `take`.** `CameraSession.shoot` turns `ImageCaptureException` into an own `PhotoFailedException`, so that `ui` and its tests do not depend on CameraX. An `IOException` while storing reports `Message.SaveFailed`, as for the camera app.
- **`openCamera` has no argument yet.** `Screen.Camera.shotOf` exists; the change `multi-shot-merge` adds the parameter when it has a use.
- **Turning the phone upside down** does not recreate the activity, so `CameraSession` listens to the display and updates the rotation of the preview. `run` therefore takes the display of the screen.
- **The tilt sensor** is only read while the activity is started; the camera itself stops with the lifecycle it is bound to.
- **Suspend `takePicture`** is the extension that camera-core 1.7.0 ships (`androidx.camera.core.takePicture`); no own `ImageCaptureExt.kt` was needed.

Checked on the release build: 16 KB alignment of all libraries (`zipalign -c -P 16`, ELF segments `0x4000`), the ML Kit registrars are kept, and the merged manifest holds what decision 2 says. The APK grew from 34.7 to 35.9 MB.

After the review: a photo that fails is reported also when the camera screen was left, for example with back during the capture. `CameraSession.run` moves to the main thread itself.