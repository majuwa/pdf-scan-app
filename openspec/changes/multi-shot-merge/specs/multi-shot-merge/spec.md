## ADDED Requirements
### Requirement: Several shots of one page
The system SHALL let the user add up to two further shots to a page, from the camera of the app or from existing photos, and SHALL let the user set the outline of each and remove a further shot.

#### Scenario: Shot from the camera
- **WHEN** the user adds a shot to page 2 and takes a photo
- **THEN** page 2 has two shots and the number of pages stays the same

#### Scenario: Without camera permission
- **WHEN** the camera permission is not granted
- **THEN** a shot can be added from existing photos

#### Scenario: Limit
- **WHEN** a page has three shots
- **THEN** no further shot can be added

#### Scenario: Shot removed
- **WHEN** the user confirms removing a further shot
- **THEN** the page is rendered without it, and its file is deleted unless another page uses it

#### Scenario: Page deleted meanwhile
- **WHEN** the page is deleted before the photo of its new shot is stored
- **THEN** no page is added and the file is removed

#### Scenario: Double page split
- **WHEN** a page with two shots is split
- **THEN** both halves have both shots, and deleting one half keeps the photos of the other

### Requirement: Replace glare with real content
The system SHALL replace an area under glare with the pixels of another shot when that shot is clean there and the alignment around the area is verified. It SHALL NOT change the page outside these areas and their seams.

#### Scenario: Glare moved between the shots
- **WHEN** two aligned shots of a printed page have their glare in different places
- **THEN** the print under the glare of the first shot is readable in the result, and no seam in brightness is visible

#### Scenario: Different exposure and colour of light
- **WHEN** the second shot is darker and warmer than the first
- **THEN** the replaced area has the brightness and colour of its surroundings

#### Scenario: Glare in the same place
- **WHEN** all shots have glare in the same place
- **THEN** that place stays as it is in the first shot and is listed in the report

#### Scenario: Printed light area
- **WHEN** a white printed box is taken for glare in every shot
- **THEN** it is not replaced

#### Scenario: Preview and export
- **WHEN** a merged page is previewed and exported with the same settings
- **THEN** both use the same shots for the same areas

#### Scenario: Report
- **WHEN** the glare of an area was replaced
- **THEN** the report no longer lists that area, and lists the glare that is left

### Requirement: Never show doubled print
The system SHALL combine shots only when their alignment is verified, and otherwise SHALL use a single shot for the whole page.

#### Scenario: Shots cannot be aligned exactly
- **WHEN** the page was bent differently in the second shot
- **THEN** no area with unverified alignment is combined

#### Scenario: One shot has clearly less glare
- **WHEN** shots of the same page cannot be combined and the second has at most half as much glare
- **THEN** the second shot is used for the whole page

#### Scenario: Another page by mistake
- **WHEN** a further shot shows a different page
- **THEN** it is not used

#### Scenario: Shifted by one line
- **WHEN** the outline of a shot is off by one line of text and the search does not find the right place
- **THEN** the shots are not combined

#### Scenario: Unreadable shot
- **WHEN** the file of a further shot cannot be read
- **THEN** the page is rendered from the other shots

### Requirement: Tell what was combined
The system SHALL show in the result view whether areas were replaced, whether one shot is used alone and which, and which shots do not match.

#### Scenario: Shot not used
- **WHEN** a shot does not match the page
- **THEN** the result view names it

### Requirement: Pages with one shot stay as they are
The system SHALL render a page with one shot as before and SHALL keep its stored readings.

#### Scenario: Reading paid for before the update
- **WHEN** a page was read with a model before the update and is unchanged
- **THEN** its answers are used and nothing is requested again
