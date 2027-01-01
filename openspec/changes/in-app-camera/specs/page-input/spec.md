## MODIFIED Requirements
### Requirement: Take a page photo
The system SHALL let the user take a photo with a camera inside the app or, while the camera permission is granted, with the phone's camera app, and SHALL add it in the resolution in which it was taken as the last page of the current scan.

#### Scenario: Photo taken
- **WHEN** the user takes a photo in the app, or takes and confirms one in the camera app
- **THEN** a new last page with that photo is added and its outline editor opens

#### Scenario: Capture cancelled
- **WHEN** the user leaves the camera without taking or confirming a photo
- **THEN** the scan is unchanged and no file of the attempt is kept

#### Scenario: App stopped while the camera is open
- **WHEN** the system stops the app in the background while the user takes a photo with the camera app, and the user confirms the photo
- **THEN** the photo is added to the scan with all earlier pages intact

#### Scenario: Result arrives before the scan is loaded
- **WHEN** the app was stopped while the camera app was open and the photo arrives before the stored scan is loaded
- **THEN** the photo is added after the scan is loaded, and no stored page is lost

#### Scenario: Camera returns no usable photo
- **WHEN** the camera reports success but the file is empty or not a readable image
- **THEN** no page is added, the file is removed, and the system says that the photo could not be read

#### Scenario: No camera app
- **WHEN** the user chooses the camera app and no app on the device can take a photo
- **THEN** the system shows a message and picking photos still works

#### Scenario: No camera
- **WHEN** the device has no camera
- **THEN** the system shows a message and picking photos still works
