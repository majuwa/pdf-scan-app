# page-input Specification

## Purpose

Defines how page photos enter the current scan, from the camera or from photos already on the phone, without losing quality or leaving stray files behind.

## Requirements

### Requirement: Take a page photo
The system SHALL let the user take a photo with the phone's camera app and SHALL add it in full resolution as the last page of the current scan.

#### Scenario: Photo taken
- **WHEN** the user takes and confirms a photo
- **THEN** a new last page with that photo is added and its outline editor opens

#### Scenario: Capture cancelled
- **WHEN** the user leaves the camera without confirming a photo
- **THEN** the scan is unchanged and no file of the attempt is kept

#### Scenario: App stopped while the camera is open
- **WHEN** the system stops the app in the background while the user takes a photo, and the user confirms the photo
- **THEN** the photo is added to the scan with all earlier pages intact

#### Scenario: Result arrives before the scan is loaded
- **WHEN** the app was stopped while the camera was open and the photo arrives before the stored scan is loaded
- **THEN** the photo is added after the scan is loaded, and no stored page is lost

#### Scenario: Camera returns no usable photo
- **WHEN** the camera app reports success but the file is empty or not a readable image
- **THEN** no page is added, the file is removed, and the system says that the photo could not be read

#### Scenario: No camera app
- **WHEN** no app on the device can take a photo
- **THEN** the system shows a message and picking photos still works

### Requirement: Add existing photos
The system SHALL let the user pick one or more existing photos and SHALL append them to the scan in the order the picker returns them.

#### Scenario: Several photos picked
- **WHEN** the user picks three photos
- **THEN** three pages are appended in the returned order

#### Scenario: Original is deleted later
- **WHEN** a picked photo is deleted from the gallery after it was added
- **THEN** the page in the scan still works

#### Scenario: Unreadable photo
- **WHEN** one of the picked files cannot be read as an image
- **THEN** the other photos are added and the system says how many files failed

### Requirement: Upright photos
The system SHALL apply the orientation stored in a photo before it is shown or processed.

#### Scenario: Photo with stored rotation
- **WHEN** a photo with a stored 90° rotation is added
- **THEN** it appears upright in the editor, the preview and the PDF
