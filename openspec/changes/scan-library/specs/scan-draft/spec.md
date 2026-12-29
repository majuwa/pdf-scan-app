## MODIFIED Requirements

### Requirement: Never lose photos of an unreadable scan
The system SHALL keep the stored scan data and all its photos when the data is damaged or from an unknown version, until the user confirms deleting that scan.

#### Scenario: Stored scan cannot be read
- **WHEN** the app starts and the stored scan data is damaged or from an unknown version
- **THEN** the app does not crash, says that the scan cannot be opened, and offers a new scan and the list of scans
- **AND** the stored data and photos are unchanged, also after further restarts

#### Scenario: New scan beside an unreadable one
- **WHEN** the user starts a new scan
- **THEN** the unreadable scan and its photos are kept

#### Scenario: Adding pages to an unreadable scan
- **WHEN** the stored scan cannot be read
- **THEN** adding pages to it is not available

### Requirement: Start a new scan
The system SHALL let the user start a new scan, and SHALL keep the scans that exist.

#### Scenario: New scan confirmed
- **WHEN** the user starts a new scan
- **THEN** an empty scan is open and the former one is in the list with all its pages

#### Scenario: Unused scan
- **WHEN** an empty scan without a name exists and the user starts a new one
- **THEN** the empty one is used, and no second empty scan is made
