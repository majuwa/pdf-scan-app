## MODIFIED Requirements

### Requirement: Export to a chosen location
The system SHALL write all pages in list order into one PDF at a location the user picks in the system file dialog. The suggested file name SHALL be the name of the scan, or contain the date when the scan has none.

#### Scenario: Successful export
- **WHEN** the user exports a scan of three pages and picks a location
- **THEN** a PDF with three pages in list order is saved there and the system confirms it

#### Scenario: File dialog cancelled
- **WHEN** the user leaves the file dialog without picking a location
- **THEN** no file is written and the scan is unchanged

#### Scenario: Named scan
- **WHEN** a scan named "Heft 3/26" is exported
- **THEN** the suggested name is "Heft 3_26.pdf"
