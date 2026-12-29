# page-geometry Specification

## Purpose

Defines how the user marks the page inside a photo and how the marked area becomes a straight page with the correct proportions.

## Requirements

### Requirement: Set the page outline
The system SHALL let the user mark the page with four corner handles that can be dragged over the photo. While a corner is dragged, an enlarged view of its position SHALL be shown.

#### Scenario: New page
- **WHEN** a page is added
- **THEN** its outline starts as a rectangle slightly inside the photo edges

#### Scenario: Corner dragged
- **WHEN** the user drags a corner and lifts the finger
- **THEN** the outline uses the new position and it is still there after reopening the page

#### Scenario: Corner dragged outside the photo
- **WHEN** the user drags a corner past the photo edge
- **THEN** the corner stops at the edge

### Requirement: Outline stays valid
The system SHALL keep the outline a convex four-sided shape with a usable area, so that a page can always be straightened.

#### Scenario: Crossing corners
- **WHEN** a drag would make the outline cross itself, become concave or collapse
- **THEN** the corner stays at its last valid position

### Requirement: Turn a page
The system SHALL let the user turn a page in steps of 90° without setting the outline again.

#### Scenario: Sideways photo
- **WHEN** the user turns a page once
- **THEN** the result is turned by 90° clockwise and shows the same page area

### Requirement: Choose the page format
The system SHALL offer A4 (the default), A5, US Letter and a custom size of 50 to 500 mm per side. The format SHALL apply to all pages of the scan.

#### Scenario: Format changed
- **WHEN** the user changes the format from A4 to A5
- **THEN** all pages are produced in A5

#### Scenario: Invalid custom size
- **WHEN** the user enters a side below 50 mm, above 500 mm or not a number
- **THEN** the system marks the field as wrong and keeps the previous format

### Requirement: Straighten to the page format
The system SHALL map the outline to a full page with the exact proportions of the chosen format. The page SHALL be landscape when the turned outline is wider than high, and portrait otherwise.

#### Scenario: Page photographed at an angle
- **WHEN** a page is photographed at an angle and the corners match the page corners
- **THEN** the page edges are parallel to the result's edges and the result has the format's proportions

#### Scenario: Landscape page
- **WHEN** the turned outline is wider than high and the format is A4
- **THEN** the result is 297 mm wide and 210 mm high

### Requirement: Trim the page edge
The system SHALL leave out a strip of 0.4% of the page at each side of the outline, so that slivers of the surface around the page do not appear. The stored corners SHALL stay unchanged, the proportions SHALL be kept and the photo SHALL NOT be enlarged.

#### Scenario: Corners slightly outside the page
- **WHEN** each corner lies up to 0.3% of the page size outside the page
- **THEN** neither the preview nor the PDF shows the surface around the page

#### Scenario: Outline after export
- **WHEN** the user reopens the outline of an exported page
- **THEN** the corners are where the user put them

### Requirement: Preview the result
The system SHALL show the straightened and colour-corrected page before export.

#### Scenario: Preview after an edit
- **WHEN** the user changes the outline, rotation, format or colour setting and opens the preview
- **THEN** the preview shows the page with the current settings

### Requirement: Suggested outline
The system SHALL suggest the outline of a new page from its photo and SHALL keep the default outline when it finds none.

#### Scenario: Page on a dark table
- **WHEN** a photo shows a light page on a dark background
- **THEN** the outline lies on the page corners

#### Scenario: No page edge
- **WHEN** the page fills the whole photo
- **THEN** the default outline is used

### Requirement: Curved edges
The system SHALL flatten a page whose top or bottom edge is curved, and SHALL let the user correct the curve.

#### Scenario: Bent page
- **WHEN** the top and bottom edge of a page bend the same way
- **THEN** lines parallel to them are straight in the result

### Requirement: Double page
The system SHALL let the user split one photo into two pages.

#### Scenario: Split
- **WHEN** the user splits a page
- **THEN** there are two pages with their own outlines, and deleting one keeps the other's photo
