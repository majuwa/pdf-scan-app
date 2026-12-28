# scan-draft Specification

## Purpose

Describes the current scan as an ordered list of pages that the user can arrange, and how it is kept safely between app starts.

## Requirements

### Requirement: Page list
The system SHALL show all pages of the current scan in order, with a page number and a thumbnail of the result.

#### Scenario: Empty scan
- **WHEN** the scan has no pages
- **THEN** the system explains how to add pages, and export is not available

### Requirement: Reorder pages
The system SHALL let the user move a page one position earlier or later, with controls that also work with a screen reader.

#### Scenario: Move a page
- **WHEN** the user moves page 3 one position earlier
- **THEN** it becomes page 2 and the former page 2 becomes page 3

#### Scenario: First page
- **WHEN** a page is first in the list
- **THEN** moving it earlier is not available

### Requirement: Delete a page
The system SHALL let the user delete a page after a confirmation, and SHALL then remove the app's copy of the photo.

#### Scenario: Page deleted
- **WHEN** the user confirms deleting page 2 of 3
- **THEN** pages 1 and 3 remain as pages 1 and 2, and the gallery is unchanged

### Requirement: Keep the current scan
The system SHALL keep the pages, their order and all settings when the app is closed or stopped by the system.

#### Scenario: App restarted
- **WHEN** the app is stopped and started again
- **THEN** the same pages, outlines and settings are shown

### Requirement: Never lose photos of an unreadable scan
The system SHALL keep the stored scan data and all its photos when the data is damaged or from an unknown version, until the user confirms starting a new scan.

#### Scenario: Stored scan cannot be read
- **WHEN** the app starts and the stored scan data is damaged or from an unknown version
- **THEN** the app does not crash, says that the scan cannot be opened, and offers to start a new scan
- **AND** the stored data and photos are unchanged, also after further restarts

#### Scenario: Adding pages to an unreadable scan
- **WHEN** the stored scan cannot be read and the user has not started a new scan
- **THEN** adding pages is not available

### Requirement: Start a new scan
The system SHALL let the user start a new scan after a confirmation, which removes all pages and their stored photos.

#### Scenario: New scan confirmed
- **WHEN** the user confirms starting a new scan
- **THEN** the page list is empty and the app keeps no photo of the old scan
