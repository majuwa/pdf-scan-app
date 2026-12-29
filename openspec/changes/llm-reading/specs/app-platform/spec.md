## MODIFIED Requirements
### Requirement: On-device processing
The system SHALL do all processing on the device and SHALL NOT send data over the network, except when the user starts a reading with their own API key after agreeing to the upload.

#### Scenario: Flight mode
- **WHEN** the device has no network connection
- **THEN** adding, editing and exporting pages work

#### Scenario: No key
- **WHEN** no API key is stored
- **THEN** the app sends nothing
