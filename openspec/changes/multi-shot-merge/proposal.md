## Why
Glare destroys print, and nothing in one photo brings it back. A second shot with the light from another side shows what the first one lost: real content, not a guess.

## What Changes
- A page can have up to 3 shots of the same page. More shots come from the camera of the app or from existing photos.
- The app aligns the further shots with the first one and replaces areas under glare with clean pixels from another shot.
- It does this only where it can verify the alignment. Otherwise it uses the single best shot and says so: a page with doubled print is worse than glare.
- The outline of each shot can be set by hand.
- The stored scan gets version 3. Versions 1 and 2 are read without loss.

Out of scope: averaging shots for less noise or more resolution, merging shots that show different parts of a page, removing shadows, focus stacking, inpainting, taking several shots automatically, OpenCV.

## Capabilities
### New Capabilities
- `multi-shot-merge`: further shots of a page, their alignment, the merge, and the fallback.

### Modified Capabilities
- `scan-draft`: deleting a page removes all its shots; scans of earlier versions stay readable.

## Impact
- No new dependency. OpenCV is not needed: the shots differ by a small perspective change, and block matching with a robust fit covers that in plain Kotlin that runs in JVM tests. OpenCV would add about 25 to 33 MB of libraries.
- `imaging`: alignment and merge. `render`: merge inside `PageRenderer`. `draft`: version 3. `ui`: shots in the page editor.
- Pages with one shot are rendered exactly as before; their stored readings stay valid.
