## ADDED Requirements
### Requirement: Glare areas
The system SHALL mark areas of a page where glare probably hides or fades content, computed from the photo before colour correction.

#### Scenario: Bright spot on a text page
- **WHEN** a page has a washed-out spot over part of the text
- **THEN** an area covering the spot is reported

#### Scenario: Evenly lit page
- **WHEN** a page is evenly lit, also when its paper is very bright
- **THEN** no area is reported

### Requirement: Review report
The system SHALL list per page its glare areas and every word that is uncertain because of glare or low recognition confidence, and SHALL say that words missing from the recognition cannot be listed, only their glare area.

#### Scenario: Uncertain word
- **WHEN** a word lies in a glare area
- **THEN** the report lists it with its page and line

#### Scenario: Page changed
- **WHEN** the user changes the outline of a page
- **THEN** the report is computed again for that page

### Requirement: Mild glare reduced
The system SHALL lower mild sheen inside glare areas and SHALL NOT fill or invent content.

#### Scenario: Sheen over a photo
- **WHEN** a mild sheen lifts the dark parts of an area
- **THEN** they are darker in the result and the area is still listed
