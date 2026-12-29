## ADDED Requirements

### Requirement: List of scans
The system SHALL keep several scans on the device and SHALL list them with name or date, number of pages and a thumbnail of the first page, the most recently changed first.

#### Scenario: Two scans
- **WHEN** the user has two scans and opens the list
- **THEN** both are shown, the one changed last on top

#### Scenario: Damaged scan
- **WHEN** the data of one scan is damaged
- **THEN** it is listed as not readable, the other scans can be opened, and its files are unchanged

### Requirement: Scan from before the library
The system SHALL show the scan that an earlier version stored as a scan of the list, with all pages, settings, readings and photos, without moving its files.

#### Scenario: App updated
- **WHEN** the app is updated from a version with one scan and started
- **THEN** that scan is open with all its pages

#### Scenario: Photo taken during the update
- **WHEN** the camera was open for that scan while the app was updated, and the photo is confirmed afterwards
- **THEN** the photo is added to that scan

### Requirement: Open a scan
The system SHALL let the user open any readable scan and SHALL open the last opened one when the app starts.

#### Scenario: Other scan opened
- **WHEN** the user opens another scan
- **THEN** its pages are shown and the first scan is unchanged

### Requirement: Rename a scan
The system SHALL let the user give a scan a name of up to 80 characters and remove it again.

#### Scenario: Renamed
- **WHEN** the user names a scan "Rhinluch" and restarts the app
- **THEN** the list shows "Rhinluch"

### Requirement: Delete a scan
The system SHALL delete a scan with its photos and readings only after a confirmation that names it, and SHALL NOT change other scans or the gallery.

#### Scenario: Deleted
- **WHEN** the user confirms deleting one of two scans
- **THEN** only the other one is listed and no file of the deleted one is kept

#### Scenario: App stopped while deleting
- **WHEN** the app is stopped during the delete
- **THEN** at the next start the scan is either complete or gone, and the rest of its files is removed

#### Scenario: Open in a second activity
- **WHEN** a scan is deleted while another activity shows it
- **THEN** that activity shows the list and cannot change the deleted scan

### Requirement: Work stays with its scan
Imports, captures, exports and AI readings SHALL finish on the scan for which they were started, whatever scan is open by then.

#### Scenario: Photo after a switch
- **WHEN** a photo is confirmed after another scan was opened
- **THEN** it is added to the scan for which the camera was opened

#### Scenario: AI reading and another scan
- **WHEN** a reading runs and the user opens another scan
- **THEN** the answers are stored in the first scan, and the second one says that another scan is being read

#### Scenario: Scan deleted during a reading
- **WHEN** the scan of a running reading is deleted
- **THEN** no further request is sent and nothing of the scan is stored again
