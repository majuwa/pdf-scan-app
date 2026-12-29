## ADDED Requirements
### Requirement: Invisible text layer
The system SHALL place each recognised word invisibly over its position in the page image, so that the PDF can be searched and copied, without changing how the page looks.

#### Scenario: Text extraction
- **WHEN** `pdftotext` reads an exported page with the words "Größe über alles"
- **THEN** it returns these words in this order

#### Scenario: Page without text
- **WHEN** a page holds only a picture
- **THEN** the export succeeds and the page has no text

#### Scenario: Recognition fails
- **WHEN** recognition fails for a page
- **THEN** the user is told and no PDF is left at the chosen location
