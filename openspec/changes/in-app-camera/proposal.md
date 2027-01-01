## Why
With the phone's camera app the user learns only after the photo that glare hides text, that it is blurred, or that the phone was tilted. Combining shots with different light also needs a camera screen inside the app.

## What Changes
- "Take photo" opens a camera inside the app (CameraX). It takes the photo in the best quality that the camera offers in its normal mode, without flash.
- One live hint at a time: blurred, glare, or phone tilted. A hint never blocks the shutter.
- **BREAKING**: the app declares the `CAMERA` permission. It asks for it only when the user opens the camera. Everything else still works without any permission.
- The phone's camera app stays reachable from the camera screen while the permission is granted. Android refuses `ACTION_IMAGE_CAPTURE` to an app that declares `CAMERA` without holding it, so without the permission the user can open the camera app on its own and add the photo with the photo picker.

Out of scope: automatic shutter, live page outline, torch and flash, zoom controls, RAW, night or HDR extensions, manual exposure, checking the photo after it was taken, staying in the camera for several pages, multi-shot merge (own change).

## Capabilities
### New Capabilities
- `in-app-camera`: camera screen, live hints, behaviour without permission.

### Modified Capabilities
- `app-platform`: the camera is the only thing that asks for a permission.
- `page-input`: taking a photo uses the camera of the app.

## Impact
- New dependencies: `androidx.camera` `camera-camera2`, `camera-lifecycle`, `camera-compose` 1.7.0. The SDK alternative, Camera2, would need own code for sessions, rotation and device quirks.
- Manifest: `CAMERA`, two optional `uses-feature` entries, one disabled CameraX service. No network permission is added.
- New package `camera`; new screen; `MainActivity` requests the permission.
- No change to the stored scan.
