# Scan restoration: findings and build brief

Goal: a Python CLI that turns phone scans of magazine or book pages (page curve, glare, colour cast) into a clean, readable, searchable PDF.

Findings come from one manual restoration: 8 magazine pages, German, phone photos stored as JPEGs in a PDF. Treat every threshold below as a starting value, not a tuned constant.

## 1. Status

| Part | Status |
|---|---|
| Colour correction, warping, glare repair | Worked, but photo corners and glare zones were entered by hand |
| Retyped text in the original layout | Worked, but all positions and text were entered by hand |
| Haiku reading glare-damaged text | Tested on 6 crops, 2 runs |
| Automatic detection of page edges, layout, glare | **Not built or tested** |
| Sonnet or Opus as second reader | **Not tested** |
| Merging several shots of one page | **Not tested** |
| Inpainting model (e.g. LaMa) | **Not tested** |

## 2. Recommended scope

**v1 (default mode): keep the page image**

1. Extract the embedded images from the PDF at native resolution. Do not re-render them.
2. Detect the page outline and flatten the page.
3. Correct illumination and colour from the paper white.
4. Detect glare and write a mask per page.
5. OCR, with an LLM only for damaged areas.
6. Output: corrected page image plus an invisible text layer.
7. Write a review report of all uncertain words and repaired image areas.

**v2 (optional): rebuild mode.** White page, retyped vector text, rectified photos. It looks best, but a wrong word becomes visible page content, so it needs human review.

**v2 (optional): multi-shot merge.** Align 2-3 photos of a page taken with different light positions and keep the glare-free pixels. This recovers real content instead of guessing it.

## 3. Image processing: what worked

### Colour and illumination
- Sample paper-only areas in about 14 px tiles and take the 75th percentile per channel.
- Fit a 2nd-degree 2D polynomial per channel with robust, iteratively reweighted least squares. Weight: `1 / (1 + (residual / 0.03)^2)`, 15 iterations.
- Divide the image by the fitted field, then multiply by about 0.97.
- This removes the colour cast and uneven light in one step.
- Pages without paper (full-bleed photos) need another reference: white text on the page, or the gains of the neighbouring page.
- The polynomial extrapolates badly into areas without paper samples.

### Geometry
- Straight photo edges: a 4-point warp is enough.
- Curved edges near the spine: a Coons patch from 4 edge polylines, PCHIP-interpolated, then `cv2.remap` with Lanczos.
- Trim about 0.4% on each side to avoid slivers of paper at photo edges.
- The scans were squeezed horizontally by about 12% (page ratio about 0.63 instead of 0.707 for A4). **Force the known page format.** Check: photos should come back to 3:2.
- Part of the page is hidden in the fold, so the visible width is not the full page width.

### Glare
- The glare was golden, so the **blue channel** kept the most text contrast. Blue channel + CLAHE (clip 6, 8x8 grid) made nearly all "lost" words readable.
- Text under glare can be inverted: light letters on a light background.
- Dividing by the paper field does not remove glare, because glare is additive. Subtract it instead.
- Mild sheen on photos: estimate the local dark floor, subtract the part above the floor of the clean area, limited to the glare mask.
- Medium sheen: match local mean and contrast to a clean neighbouring area.
- Fully destroyed areas: only fill or inpainting is possible. **This is invented content and must be reported.**
- Mirroring a neighbouring area created a visible duplicate of a bird. Check fills for duplicated objects.

### Finishing
- Light contrast curve, saturation about 1.15, mild non-local-means denoising, light unsharp mask.
- Smooth gradients need a little noise to prevent banding.

## 4. Text recognition

### Tesseract
- Many errors on this material: i/l confusion, lost umlauts, merged words.
- Very poor on white text over a photo.
- Useful for word boxes, for confidence values and as an independent cross-check.

### Haiku test
Six glare-damaged crops, 471 words. Each crop was given as a colour image and as a blue-channel CLAHE image. Two independent runs.

| | Run 1 | Run 2 |
|---|---|---|
| Correct | 459 (97.5%) | 463 (98.3%) |
| Wrong or missing | 12 | 8 |
| Of those, not marked as uncertain | 4 | 0 |
| Words marked as uncertain | 63 | 62 |

- Both runs made some identical mistakes: `Schwärme` -> `Schwäne`, `abzustellen` -> `ausweichen`, `Panasonic G9` -> `Brennweite 50`. **Agreement between two runs does not prove a word is right.**
- Every shared mistake was marked as uncertain.
- Unmarked mistakes were mostly dropped words (`ohne`, `stabiles`, `es`). Comparing the runs caught all of them.
- Most words marked as uncertain were correct, so they need a check, not a rejection.
- Limits: one magazine, two runs, and the reference is a reading of the same scan, not the printed page.

### Decision rule
Align both runs word by word (e.g. `difflib.SequenceMatcher`), then:

| Condition | Action |
|---|---|
| Same word, unmarked in both runs | Accept |
| Runs differ, or a word is missing in one | Escalate |
| Marked as uncertain in either run | Escalate |
| Numbers, names, camera models in a glare zone | Escalate, even if both runs agree |
| Still uncertain after escalation | Keep the best reading and list it for human review |

Escalation path: Haiku twice -> Sonnet -> Opus -> human.

### Prompt that worked
```text
Transcribe the crop completely. Keep the printed line breaks and
end-of-line hyphens exactly. Text may be faint, inverted (light on
light) or partly missing. Mark words so:
- clearly legible: plain
- some letters unreadable, word inferred: [g:word]
- not inferable: [?]
Do not silently guess: anything inferred must carry [g:...].
```
Improvements to try: return JSON with a status per word, and ask for a word count per line to catch dropped words.

### Model notes
- API model IDs: `claude-haiku-5-5`, `claude-sonnet-5-6`, `claude-opus-5-6`. Check the current docs before coding.
- Claude reads images but does not generate them. Photo repair needs an inpainting model.
- Take exact coordinates from OpenCV, Tesseract or a layout model, not from the LLM.
- Read the API key from an environment variable. Never store it in the repo.

## 5. Suggested structure

```text
scanfix/
  cli.py         # scanfix input.pdf -o out.pdf --page-size A4 --lang deu
  extract.py     # embedded images from the PDF
  geometry.py    # page outline, dewarping, aspect ratio
  color.py       # paper field, white balance, finishing
  glare.py       # glare mask, sheen removal, optional inpainting
  layout.py      # text blocks, photos, reading order
  ocr.py         # Tesseract words, boxes, confidence
  llm.py         # crops, prompt, two runs, escalation, caching
  merge.py       # word alignment and decision rule
  pdf_out.py     # page image + invisible text layer
  report.py      # uncertain words and repaired areas
tests/
```

Libraries used: `opencv-python`, `numpy`, `scipy`, `reportlab`, `fonttools`, Poppler (`pdfimages`, `pdftoppm`, `pdftotext`), `tesseract` with `deu`.

ReportLab notes:
- Word spacing is ignored for TrueType fonts, so place justified text word by word.
- Text render mode 3 makes text invisible but searchable.

## 6. Core code

```python
import cv2
import numpy as np


def paper_field(img, boxes, tile=22):
    """img: float32 BGR 0..1; boxes: paper-only areas (x0, y0, x1, y1) in px."""
    h, w = img.shape[:2]
    X, Y, C = [], [], []
    for x0, y0, x1, y1 in boxes:
        for y in range(y0, y1 - tile, tile):
            for x in range(x0, x1 - tile, tile):
                p = img[y:y + tile, x:x + tile].reshape(-1, 3)
                X.append(x / w)
                Y.append(y / h)
                C.append(np.percentile(p, 75, axis=0))
    X, Y, C = map(np.array, (X, Y, C))

    def basis(x, y):
        return np.stack([np.ones_like(x), x, y, x * x, x * y, y * y], -1)

    A, W = basis(X, Y), np.ones(len(X))
    for _ in range(15):
        co = np.linalg.lstsq(A * W[:, None], C * W[:, None], rcond=None)[0]
        r = (C - A @ co).mean(1)
        W = 1 / (1 + (r / 0.03) ** 2)
    yy, xx = np.mgrid[0:h:8, 0:w:8]
    f = (basis(xx / w, yy / h) @ co).astype(np.float32)
    return np.clip(cv2.resize(f, (w, h)), 0.45, 1)


# corrected = img / paper_field(img, boxes) * 0.97


def enhance_glare_text(crop_bgr, scale=2.6):
    """uint8 BGR in, grey image for the LLM out. For golden glare."""
    g = cv2.resize(crop_bgr[..., 0], None, fx=scale, fy=scale,
                   interpolation=cv2.INTER_LANCZOS4)
    return cv2.createCLAHE(6, (8, 8)).apply(g)
```

In `enhance_glare_text`, choose the channel by measured text contrast instead of always using blue: other lamps give other glare colours.

## 7. Test data and acceptance criteria

- Input: the original 8-page scan PDF.
- Reference text: `pdftotext Naturfotografie_im_Rhinluch.pdf -`. Pages 1-8 of the PDF are magazine pages 26-33.
- Hard text areas: PDF page 4 (left column) and PDF page 8 (deer caption and left column).
- Hard photo areas: PDF page 6 (storks on the nest, left quarter) and PDF page 1 (streak near the fold).
- Least certain reference value: `Panasonic G9` on PDF page 8. Check it against the printed magazine.

v1 is acceptable when:
1. No wrong word passes without being listed in the report.
2. Paper areas are neutral and even, with no visible colour cast.
3. Text lines are straight and the page has the correct aspect ratio.
4. Every filled or inpainted area is listed in the report.
5. It runs without an API key, using Tesseract only, and lists low-confidence words.

## 8. Build order

1. Extraction, colour correction and PDF output, with paper areas set by hand.
2. Automatic page outline, paper detection and dewarping.
3. Glare mask and text enhancement.
4. OCR text layer and report.
5. LLM reading with the decision rule. Test Haiku alone, then Haiku + Sonnet.
6. Optional: multi-shot merge, inpainting, rebuild mode.
