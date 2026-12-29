## Why
Text under glare is read wrongly or not at all, and the user cannot tell where to check.

## What Changes
- A glare mask computed from the original pixels of each page.
- A review report: per page the glare areas and the words that are uncertain.
- Mild sheen can be reduced inside the glare mask, as in the manual trial; this is off unless the user switches it on for a page. Destroyed areas are left as they are and listed.

Out of scope: filling destroyed areas, inpainting, multi-shot merge, editing words, LLM reading.

## Capabilities
### New Capabilities
- `review-report`: finds glare and lists what a person should check.

## Impact
No new dependency. New screen. Draft folder gets one stored reading per page. Thresholds are untuned (roadmap spike D has no real glare pages in this environment).
