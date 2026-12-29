## RENAMED Requirements
- FROM: `### Requirement: No permission prompts`
- TO: `### Requirement: Only the camera asks for permission`

## MODIFIED Requirements
### Requirement: Only the camera asks for permission
The system SHALL ask for no Android permission except the camera permission, SHALL ask for that one only after the user chose to take a photo, and SHALL keep every other function working without it.

#### Scenario: First use
- **WHEN** the user picks photos, edits pages and exports a PDF on a fresh installation
- **THEN** no permission dialog of the app appears

#### Scenario: First photo
- **WHEN** the user chooses to take a photo for the first time
- **THEN** the camera permission is asked for, and no other

#### Scenario: Permission refused
- **WHEN** the user refuses the camera permission
- **THEN** adding existing photos, editing, the report and the export work as before

#### Scenario: Merged manifest
- **WHEN** the app is built
- **THEN** its only Android permissions are internet and camera, and the camera is not a required feature
