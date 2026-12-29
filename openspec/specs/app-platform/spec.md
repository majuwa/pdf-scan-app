# app-platform Specification

## Purpose

Collects the rules that hold for the whole app: where data is processed, which permissions the app needs and which languages it speaks.

## Requirements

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

### Requirement: No permission prompts
The system SHALL work without asking the user for any Android permission.

#### Scenario: First use
- **WHEN** the user takes a photo, picks photos and exports a PDF on a fresh installation
- **THEN** no permission dialog of the app appears

### Requirement: English and German
The system SHALL show all its text in German when the device language is German and in English otherwise. German text SHALL address the user informally ("du").

#### Scenario: German device
- **WHEN** the device language is German
- **THEN** all app text is German

#### Scenario: Other language
- **WHEN** the device language is French
- **THEN** all app text is English

### Requirement: Light and dark appearance
The system SHALL follow the light or dark setting of the device.

#### Scenario: Dark mode
- **WHEN** the device uses dark mode
- **THEN** the app uses dark surfaces, and text and system bar icons stay readable
