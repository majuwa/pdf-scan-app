# text-recognition Specification

## Purpose

Covers reading the words of a page on the device, without a network and without usage reporting.

## Requirements

### Requirement: On-device recognition
The system SHALL read the text of each exported page on the device, without a network connection and without an API key.

#### Scenario: Flight mode
- **WHEN** the device has no network connection and the user exports a German page
- **THEN** the words, umlauts included, are stored in the PDF

### Requirement: No usage reporting
The system SHALL NOT send usage data of the recognition library.

#### Scenario: Merged manifest
- **WHEN** the app is built
- **THEN** the merged manifest holds no datatransport service or receiver
