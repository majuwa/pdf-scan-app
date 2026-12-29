## ADDED Requirements
### Requirement: Scans of earlier versions
The system SHALL open scans that earlier versions of the app stored, with all pages, outlines, settings and readings.

#### Scenario: Scan without shots
- **WHEN** a scan stored in format version 1 or 2 is opened
- **THEN** all its pages, their order, outlines and settings are the same, and no photo is deleted

## MODIFIED Requirements
### Requirement: Delete a page
The system SHALL let the user delete a page after a confirmation, and SHALL then remove the app's copies of the photos of all its shots that no other page uses.

#### Scenario: Page deleted
- **WHEN** the user confirms deleting page 2 of 3
- **THEN** pages 1 and 3 remain as pages 1 and 2, and the gallery is unchanged

#### Scenario: Page with several shots deleted
- **WHEN** the user deletes a page with three shots that no other page uses
- **THEN** the app keeps none of the three files
