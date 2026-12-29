# pdf-export Specification

## Purpose

Turns the pages of the current scan into one standard PDF file at a location the user chooses, without leaving broken files behind.

## Requirements

### Requirement: Export to a chosen location
The system SHALL write all pages in list order into one PDF at a location the user picks in the system file dialog, with a suggested file name that contains the date.

#### Scenario: Successful export
- **WHEN** the user exports a scan of three pages and picks a location
- **THEN** a PDF with three pages in list order is saved there and the system confirms it

#### Scenario: File dialog cancelled
- **WHEN** the user leaves the file dialog without picking a location
- **THEN** no file is written and the scan is unchanged

### Requirement: Correct page size
Each PDF page SHALL have the physical size of the chosen format and orientation, with the page image filling it completely.

#### Scenario: A4 page
- **WHEN** an A4 portrait page is exported
- **THEN** the PDF page measures 210 × 297 mm within 0.1 mm

### Requirement: Print quality without upscaling
The system SHALL produce page images at up to 300 dpi with the same resolution on both axes and SHALL NOT enlarge the photo on either axis. For pages up to A4, only very large photos SHALL be reduced further to save memory. Larger custom sizes SHALL be limited to 12 megapixels per page.

#### Scenario: High-resolution photo
- **WHEN** the outline covers more pixels than an A4 page needs at 300 dpi, and its bounding box has at most 24 megapixels
- **THEN** the page image has 300 dpi

#### Scenario: Very large photo
- **WHEN** an upright A4 page fills a photo so that the outline's bounding box has more than 24 megapixels
- **THEN** the page image has at least 200 dpi

#### Scenario: Squeezed page
- **WHEN** the outline gives 280 dpi along the width and 320 dpi along the height
- **THEN** the page image has 280 dpi on both axes

#### Scenario: Small photo
- **WHEN** the outline covers fewer pixels than the page needs at 300 dpi
- **THEN** the page image has a lower resolution that matches the photo

### Requirement: Progress and cancel
The system SHALL show the export progress per page and SHALL let the user cancel.

#### Scenario: Export cancelled
- **WHEN** the user cancels a running export
- **THEN** the export stops, the unfinished file is removed where the location allows it, and the scan is unchanged

### Requirement: No broken file after an error
The system SHALL report a failed export and SHALL NOT present an incomplete file as finished.

#### Scenario: Storage full
- **WHEN** writing fails during the export
- **THEN** the system shows an error, removes the unfinished file where the location allows it, and the user can try again

#### Scenario: App stopped during the export
- **WHEN** the system stops the app while the PDF is being saved
- **THEN** the scan is intact at the next start, temporary files of the export are removed, and the export is not reported as finished

### Requirement: No photo metadata in the PDF
The PDF SHALL NOT contain metadata of the source photos, such as location, time or device.

#### Scenario: Photo with location
- **WHEN** a photo with GPS data is exported
- **THEN** the PDF contains no GPS data

### Requirement: Invisible text layer
The system SHALL place each recognised word invisibly over its position in the page image, so that the PDF can be searched and copied, without changing how the page looks.

#### Scenario: Text extraction
- **WHEN** `pdftotext` reads an exported page with the words "Größe über alles"
- **THEN** it returns these words in this order

#### Scenario: Page without text
- **WHEN** a page holds only a picture
- **THEN** the export succeeds and the page has no text

#### Scenario: Recognition fails
- **WHEN** recognition fails for a page
- **THEN** the user is told and no PDF is left at the chosen location
