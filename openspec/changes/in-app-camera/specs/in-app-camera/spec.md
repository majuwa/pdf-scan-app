## ADDED Requirements
### Requirement: Camera screen
The system SHALL show the whole area that the photo will hold, SHALL take the photo without flash, and SHALL ignore further presses of the shutter until the photo is stored or has failed.

#### Scenario: Shutter pressed twice
- **WHEN** the user presses the shutter twice in quick succession
- **THEN** one photo is added

#### Scenario: Photo fails
- **WHEN** the camera cannot take the photo or does not finish in time
- **THEN** the system says so, no page and no file is added, and the user can try again

#### Scenario: Camera cannot be opened
- **WHEN** another app uses the camera or it is disabled
- **THEN** the camera screen says so and the user can go back

### Requirement: Live hints
The system SHALL show while the camera is open when the picture is blurred, when glare is visible, or when the phone is tilted, at most one hint at a time, and SHALL NOT prevent taking the photo.

#### Scenario: Glare spot
- **WHEN** a clipped bright spot lies on an otherwise normally exposed page
- **THEN** the glare hint is shown

#### Scenario: Bright even page
- **WHEN** the page is evenly lit
- **THEN** no glare hint is shown

#### Scenario: Blurred picture
- **WHEN** the edges of the print are spread over several pixels
- **THEN** the blur hint is shown

#### Scenario: Nothing to judge
- **WHEN** the picture has too little print to judge its sharpness
- **THEN** no blur hint is shown

#### Scenario: Tilted phone
- **WHEN** the phone is held 20 degrees from level and there is neither blur nor glare
- **THEN** the tilt hint is shown

#### Scenario: Shutter with a hint
- **WHEN** a hint is shown and the user presses the shutter
- **THEN** the photo is taken

#### Scenario: Screen reader
- **WHEN** a hint appears while TalkBack is on
- **THEN** it is announced

### Requirement: Without camera permission
The system SHALL explain why the camera needs the permission and SHALL offer to grant it, to open the phone's camera app, and to add existing photos.

#### Scenario: Refused once
- **WHEN** the user refused the permission and may be asked again
- **THEN** "Allow camera" asks again

#### Scenario: Refused for good
- **WHEN** Android no longer shows the permission dialog
- **THEN** the app settings can be opened, and the camera starts after the permission was granted there

#### Scenario: Camera app without permission
- **WHEN** the user opens the camera app without having granted the permission
- **THEN** the app does not crash, and says that the photo can be added from the photos afterwards

#### Scenario: Permission withdrawn
- **WHEN** the permission is withdrawn before the camera is opened again
- **THEN** the explanation is shown instead of the camera
