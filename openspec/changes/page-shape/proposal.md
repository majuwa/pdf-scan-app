## Why
The user sets every outline by hand, and pages that bend near the spine keep curved lines.

## What Changes
- The app suggests the outline of a new page.
- Top and bottom edges can be curved, suggested automatically and adjustable by hand; the page is flattened with a Coons patch.
- A photo of a double page can be split into two pages.

Out of scope: text-line based dewarping, a neural dewarping model (UVDoc), PDF import.

## Capabilities
### Modified Capabilities
- `page-geometry`: suggested and curved outlines, splitting.

## Impact
Own code, no OpenCV. The draft format gains optional fields; old drafts stay readable. Quality of the suggestion is untested on real photos in this environment.
