## ADDED Requirements

### Requirement: Fill plain background on request
The system SHALL offer per page to cover glare on plain background with the colour of its surroundings, off by default.

#### Scenario: Not switched on
- **WHEN** the switch is off
- **THEN** no pixel is changed by it

#### Scenario: Spot in an even sky
- **WHEN** the switch is on and a washed-out spot without structure lies in an evenly graded area away from text
- **THEN** the spot has the colour of its surroundings, in the preview and in the PDF

### Requirement: Never fill content
The system SHALL NOT fill an area that shows any structure or anything darker than its surroundings, that is not washed out, that has uneven surroundings, that lies near recognised text, on a page without recognised text, or that touches the page border.

#### Scenario: Glare within a paragraph
- **WHEN** a glare spot covers a line between two recognised lines
- **THEN** it is not filled

#### Scenario: Bird at the edge of the spot
- **WHEN** an object lies in the surroundings of the spot
- **THEN** it is not filled, and no copy of the object appears anywhere

#### Scenario: Faint letters in the spot
- **WHEN** letters are still faintly visible in the spot
- **THEN** it is not filled

#### Scenario: White printed box
- **WHEN** a sharply bounded white box on a tinted background is taken for glare
- **THEN** it is not filled

### Requirement: Recognition sees the original
The system SHALL use the unfilled page for text recognition, glare detection and cut-outs that are sent to a model.

#### Scenario: Switch changed after a reading
- **WHEN** the user switches filling on after areas were read by a model
- **THEN** the stored answers stay valid and nothing is asked again

### Requirement: Compare with the original
The preview SHALL show how many areas are filled and SHALL let the user see the page without the fill.

#### Scenario: Nothing qualifies
- **WHEN** the switch is on and no area qualifies
- **THEN** the preview says so
