## Why
On-device OCR fails on glare-damaged text. In the manual trial Haiku read it with 97.5-98.3% correct words.

## What Changes
- Optional reading of difficult areas through OpenRouter with the user's own key: two Haiku runs, a decision rule, escalation to Sonnet and Opus, everything uncertain listed in the report.
- Settings for key, strict privacy and model IDs; consent before the first upload.
- **BREAKING** for `app-platform`: data can leave the device when the user asks for it.

Out of scope: sign-in with PKCE, photo repair, whole-page upload, rebuild mode, background execution after the process is stopped, batch API, prompt caching.

## Capabilities
### New Capabilities
- `llm-reading`: reads difficult areas with a model.
### Modified Capabilities
- `app-platform`: on-device processing becomes the default, not the only way.

## Impact
`INTERNET` permission (no prompt). No new dependency (`HttpURLConnection`, Android Keystore). Costs money on the user's key. Not testable against the real service here.
