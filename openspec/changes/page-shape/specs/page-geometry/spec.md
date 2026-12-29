## ADDED Requirements
### Requirement: Suggested outline
The system SHALL suggest the outline of a new page from its photo and SHALL keep the default outline when it finds none.

#### Scenario: Page on a dark table
- **WHEN** a photo shows a light page on a dark background
- **THEN** the outline lies on the page corners

#### Scenario: No page edge
- **WHEN** the page fills the whole photo
- **THEN** the default outline is used

### Requirement: Curved edges
The system SHALL flatten a page whose top or bottom edge is curved, and SHALL let the user correct the curve.

#### Scenario: Bent page
- **WHEN** the top and bottom edge of a page bend the same way
- **THEN** lines parallel to them are straight in the result

### Requirement: Double page
The system SHALL let the user split one photo into two pages.

#### Scenario: Split
- **WHEN** the user splits a page
- **THEN** there are two pages with their own outlines, and deleting one keeps the other's photo
