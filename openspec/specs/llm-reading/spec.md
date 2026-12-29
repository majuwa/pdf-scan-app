# llm-reading Specification

## Purpose

Covers the optional reading of difficult areas by a model through OpenRouter: what is sent and when, how two readings are decided, and how cost and failures are limited.

## Requirements

### Requirement: Own key, consent, crops only
The system SHALL send data only after the user entered an OpenRouter key, agreed to uploading, and started the reading, and SHALL send only crops of difficult areas.

#### Scenario: No key
- **WHEN** no key is stored
- **THEN** nothing is sent and recognition, report and export work

#### Scenario: Consent refused
- **WHEN** the user declines the consent
- **THEN** nothing is sent

### Requirement: Two readings and a decision rule
The system SHALL read each area twice and SHALL accept a word without escalation only when both readings agree, neither marks it uncertain, and it is not a number or capitalised word in a glare area.

#### Scenario: Readings differ
- **WHEN** the two readings give different words
- **THEN** the area is read by a stronger model

#### Scenario: Still uncertain
- **WHEN** a word stays uncertain after escalation
- **THEN** the best reading is used and the word is listed in the report

#### Scenario: Strict privacy
- **WHEN** strict privacy is on
- **THEN** requests demand zero data retention and Opus is not called

### Requirement: Never pay twice
The system SHALL store every finished reading and SHALL NOT request it again for an unchanged page.

#### Scenario: Truncated answer
- **WHEN** an answer is cut at its limit of words
- **THEN** it is asked for once more with a higher limit

#### Scenario: Cancel and resume
- **WHEN** the user cancels and starts again
- **THEN** only the missing readings are requested

### Requirement: Failures and limits
The system SHALL stop with a clear message on an invalid key or missing credit, SHALL limit the calls of one run, and SHALL list what it did not read.

#### Scenario: No credit
- **WHEN** the service answers 402
- **THEN** the user is told, finished readings are kept and the PDF can still be exported

#### Scenario: Limit reached
- **WHEN** a run reaches its limit of calls or uploaded area
- **THEN** the remaining areas are listed in the report

#### Scenario: Refused content
- **WHEN** moderation refuses the content of one area
- **THEN** the run goes on with the next area

### Requirement: Only real text replaces recognised text
The system SHALL NOT put refusals or remarks of a model into the PDF, and SHALL keep the recognised text where an answer is not confirmed by enough of the recognised words.

#### Scenario: Refusal
- **WHEN** a model answers that it cannot transcribe the crop
- **THEN** the recognised text stays and the area is listed

#### Scenario: Line hidden by glare
- **WHEN** a model reads a line that was not recognised under glare
- **THEN** the line is put where the glare is and its words are listed

### Requirement: Only the counted pages
The system SHALL upload nothing of a page that changed after its areas were named to the user.

#### Scenario: Edit during a run
- **WHEN** the user edits a page while a run reads
- **THEN** no further request is made for that page
