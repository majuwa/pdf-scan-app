# colour-correction Specification

## Purpose

Removes colour cast and uneven light from a page by using its blank paper as the white reference, and stays predictable when a page shows little or no paper.

## Requirements

### Requirement: Correct light from the paper white
The system SHALL find paper areas automatically and SHALL remove colour cast and uneven light, so that paper looks neutral and evenly bright.

#### Scenario: Warm light with a falloff
- **WHEN** a mostly white page is photographed in warm light that gets darker towards one side
- **THEN** paper areas in the result are neutral and equally bright on both sides

#### Scenario: Page with text and photos
- **WHEN** a page has text and printed photos next to enough paper
- **THEN** the printed photos do not change the brightness of the paper around them

#### Scenario: Strong warm light
- **WHEN** paper appears in the photo as red 0.62, green 0.52, blue 0.38 (of 1.0)
- **THEN** the paper in the result is neutral, with channel differences below 0.02

#### Scenario: Large photo on a text page
- **WHEN** a printed photo covers one half of the page, the other half is text on paper, and the light falls off along the paper
- **THEN** the paper is evenly bright along the falloff

#### Scenario: Preview and export
- **WHEN** a page is previewed and then exported with the same settings
- **THEN** both use the same correction

### Requirement: Fall back when paper is scarce
The system SHALL use one uniform correction for the page when paper is found only in a small part of it, and SHALL leave colours unchanged when no usable paper is found.

#### Scenario: Paper in one corner only
- **WHEN** usable paper is found only in a small part of the page
- **THEN** the same correction is applied to the whole page

#### Scenario: Full-page photo without paper
- **WHEN** no usable paper is found
- **THEN** colours stay unchanged

### Requirement: Bounded correction
The system SHALL limit the correction in areas without paper to the range measured on the paper.

#### Scenario: Dark photo at the page edge
- **WHEN** a dark photo without paper covers one side of the page
- **THEN** it is not brightened more than the darkest paper area of that page, apart from a small tolerance

### Requirement: Tell and control the correction
The system SHALL show for each page whether uneven light was corrected, one uniform correction was used, or colours are unchanged, and SHALL let the user switch correction off per page.

#### Scenario: No paper found
- **WHEN** the preview of a page without usable paper is shown
- **THEN** the system says that no paper was found and colours are unchanged

#### Scenario: Correction switched off
- **WHEN** the user switches correction off for a page
- **THEN** the preview and the PDF show that page with its original colours, and other pages are unaffected
