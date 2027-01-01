## ADDED Requirements

### Requirement: Filled areas in the report
The report SHALL list every filled area with its position and SHALL say that its content does not come from the photo.

#### Scenario: One area filled
- **WHEN** one area of a page was filled
- **THEN** the report lists it as filled, and its glare area as well

#### Scenario: Nothing filled
- **WHEN** the switch is on and no area qualified
- **THEN** no area is listed as filled
