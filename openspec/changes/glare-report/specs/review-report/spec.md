## ADDED Requirements
### Requirement: Glare areas
The system SHALL mark areas of a page where glare probably hides or fades content, computed from the photo before colour correction.

#### Scenario: Bright spot on a text page
- **WHEN** a page has a washed-out spot over part of the text
- **THEN** an area covering the spot is reported

#### Scenario: Evenly lit page
- **WHEN** a page is evenly lit, also when its paper is very bright
- **THEN** no area is reported

#### Scenario: Paper too bright to judge
- **WHEN** the paper of a page is so bright that glare cannot be told from it
- **THEN** the report says that glare could not be judged on that page

### Requirement: Review report
The system SHALL list per page its glare areas and every word that is uncertain because of glare or low recognition confidence, and SHALL say that words missing from the recognition cannot be listed, only their glare area.

#### Scenario: Uncertain word
- **WHEN** a word lies in a glare area
- **THEN** the report lists it with its page and line

#### Scenario: Page changed
- **WHEN** the user changes the outline of a page
- **THEN** the report is computed again for that page

### Requirement: Mild glare reduced
The system SHALL offer per page to lower mild sheen, off by default. When on, it SHALL lower it only inside glare areas with evidence of glare and SHALL NOT fill or invent content.

#### Scenario: Not switched on
- **WHEN** the user has not switched on the reduction for a page
- **THEN** the pixels of the page are not changed by it

#### Scenario: Sheen over a photo
- **WHEN** the reduction is on and a mild sheen with a soft border lifts the dark parts of an area
- **THEN** they are darker in the result and the area is still listed

#### Scenario: Printed light area
- **WHEN** the reduction is on and a page has a sharply bounded light box or stripe
- **THEN** it is left as it is
