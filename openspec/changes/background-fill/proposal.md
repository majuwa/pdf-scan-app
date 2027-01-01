## Why
A glare spot on a plain background, such as sky or a tinted area, stays as a bright patch. It holds nothing to restore, but it disturbs the page.

## What Changes
- A switch "Fill glare on plain background" per page, off by default.
- Only washed-out spots without any structure, surrounded by an even background and away from text, are covered with the colour of their surroundings. In any doubt nothing happens.
- Each filled area is listed in the review report as not coming from the photo.
- The preview shows the filled page and can show the original.

Out of scope: repairing pictures or text, copying patches from other parts of the page, neural inpainting, choosing areas by hand.

## Capabilities
### New Capabilities
- `background-fill`: covers glare on plain background.
### Modified Capabilities
- `review-report`: lists filled areas.

## Impact
No new dependency. New package `fill`. `PageReading` gets an optional part, the draft version becomes 6. Builds on `rebuild-mode`, whose `PageFinisher` applies the fill.
