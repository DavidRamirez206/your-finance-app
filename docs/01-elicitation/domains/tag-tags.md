# TAG — Tags

> Requirements catalog for the tags domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

User-defined tags and their management. How many tags a transaction takes is in TRX; tags as budget
scope in BUD.

## Functional requirements

### FR-TAG-001 — Create a tag

- **Statement:** The user can create a tag with a name and a color, after confirming, also from any form that takes tags: there the new tag stays chosen.
- **Source:** SRC L114; DEC-067, DEC-225
- **Status:** confirmed
- **Rules:** BR-TAG-001, BR-XCT-010, BR-XCT-016

### FR-TAG-002 — List and search tags

- **Statement:** The user can see all tags and search them, with results updating while typing, and create a new tag from that list.
- **Source:** SRC L114, L420
- **Status:** confirmed
- **Rules:** BR-XCT-012

### FR-TAG-003 — Edit a tag

- **Statement:** The user can change a tag's name and color, after confirming.
- **Source:** SRC L420
- **Status:** confirmed
- **Rules:** BR-TAG-001, BR-XCT-010

### FR-TAG-004 — Delete a tag

- **Statement:** The user can delete a tag that nothing references, after confirming.
- **Source:** SRC L420; DEC-020
- **Status:** confirmed
- **Rules:** BR-TAG-002, BR-XCT-010

### FR-TAG-005 — Attach and detach tags

- **Statement:** The user can attach tags to transactions and planned payments and detach them after confirming.
- **Source:** SRC L114, L258
- **Status:** confirmed
- **Rules:** BR-TRX-006, BR-XCT-010
- **Screen notes:** UI-TAG-001

## Business rules

### BR-TAG-001 — Tag name and color

- **Rule:** The name has 1–30 characters with spaces counted and is unique among the user's tags (ignoring letter case and accents). The color is required: a default palette color or a custom color.
- **On violation:** The tag is not saved.
- **Source:** SRC L114; DEC-023
- **Status:** assumed
- **Assumption:** Name and color are from the source; length, uniqueness and color options are team proposals.
- **Applies to:** FR-TAG-001, FR-TAG-003

### BR-TAG-002 — Tags in use cannot be deleted

- **Rule:** A tag cannot be deleted while a transaction that is not deleted, a planned payment or a budget references it. Deleting a tag referenced only by deleted transactions is allowed; those transactions lose the tag.
- **On violation:** Deletion is refused, naming what references it.
- **Source:** DEC-020, DEC-096
- **Status:** confirmed
- **Applies to:** FR-TAG-004

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-006 | Transactions | Up to 3 tags per transaction. |
| BR-BUD-003 | Budgets | Tags as budget scope. |
