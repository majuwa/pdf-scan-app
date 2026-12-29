## ADDED Requirements

### Requirement: Retyping is a choice per page
The system SHALL offer per page to retype its text, off by default. Without it, preview and PDF SHALL be those of the page image.

#### Scenario: Not switched on
- **WHEN** no page has the switch on
- **THEN** the PDF is the same as without this feature

#### Scenario: Page changed afterwards
- **WHEN** the user changes outline, turn, correction, glare reduction or format of a page with retyped text
- **THEN** the page is shown and exported as page image until the user switches retyping on again

### Requirement: Retyped page
On a page with the switch on, the system SHALL show recognised words as real, selectable text at their place on a white page, with an embedded font, and SHALL keep pictures as rectified parts of the page image.

#### Scenario: Text page with a photo
- **WHEN** a page with text on paper and a photo is exported with retyping
- **THEN** the text is drawn as text, the photo is unchanged, and the paper is white

#### Scenario: Text extraction
- **WHEN** `pdftotext` reads the page
- **THEN** it returns the words once, in reading order, umlauts included

#### Scenario: Font in the file
- **WHEN** `pdffonts` reads the PDF
- **THEN** the visible font is embedded, a subset and has a Unicode map

### Requirement: Doubt keeps the original
The system SHALL keep the original picture of every word that is uncertain, lies under glare, was read by a model only, is not on plain paper or does not fit its place, and of everything that was not recognised.

#### Scenario: Uncertain word in a line
- **WHEN** one word of a line was recognised with low confidence
- **THEN** its picture stays at its place, it can still be found by search, and the words around it are retyped

#### Scenario: Recognition left out a mark
- **WHEN** a full stop, hyphen, footnote sign or the dots of an umlaut are printed at a word and missing in its recognised text
- **THEN** the picture of that word stays

#### Scenario: Letters that touch
- **WHEN** two letters of a word touch and a sign at the word is missing in its recognised text
- **THEN** the picture of that word stays

#### Scenario: Unrecognised line
- **WHEN** the recognition missed a printed line
- **THEN** the picture of that line stays

#### Scenario: Tinted box
- **WHEN** text stands in a tinted box
- **THEN** the box with its text stays a picture

#### Scenario: Area under glare
- **WHEN** a part of the page is under glare
- **THEN** it stays as it is and is not replaced by white

### Requirement: Fall back to the page image
The system SHALL export the page image and say why when no paper white is found, the text cannot be read, no word can be retyped, or pictures cover most of the page.

#### Scenario: Full-page photo
- **WHEN** retyping is switched on for a full-page photo
- **THEN** the page image is shown and exported, with the reason

### Requirement: Check before the export
The system SHALL show the retyped page when it is switched on, SHALL let the user mark retyped words, compare with the original, zoom and put the picture of a word back, and SHALL ask before an export that contains retyped text.

#### Scenario: Wrong word
- **WHEN** the user taps a wrong retyped word
- **THEN** its original picture is shown there, in the preview and in the PDF

#### Scenario: Export
- **WHEN** the user exports a scan with retyped pages
- **THEN** the system names these pages and exports only after a confirmation

#### Scenario: A later reading with a model
- **WHEN** a later reading doubts fewer words than the one the user saw
- **THEN** retyping is off until the user switches it on again

#### Scenario: Put back words and a new shape
- **WHEN** outline, turn, format or shots changed after words were put back
- **THEN** the system says that they are forgotten before retyping is switched on again

#### Scenario: Preview and export
- **WHEN** a retyped page is previewed and then exported unchanged
- **THEN** both contain the same retyped words
