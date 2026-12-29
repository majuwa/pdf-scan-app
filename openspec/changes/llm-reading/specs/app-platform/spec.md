## MODIFIED Requirements
### Requirement: On-device processing
The system SHALL do all processing on the device and SHALL NOT send data over the network, except when the user starts a reading with their own API key after agreeing to the upload, or asks to test that key, which sends the key only. This also holds for the libraries of the app.

#### Scenario: Flight mode
- **WHEN** the device has no network connection
- **THEN** adding, editing and exporting pages work

#### Scenario: No key
- **WHEN** no API key is stored
- **THEN** the app sends nothing

#### Scenario: Test the key
- **WHEN** the user tests the stored key
- **THEN** only the key is sent

#### Scenario: Usage reporting
- **WHEN** the app is built
- **THEN** it holds no component through which a library could report usage
