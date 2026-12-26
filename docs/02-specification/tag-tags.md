# TAG — Tags: specification

> Detailed specification of the tags domain.
> Requirements: `../01-elicitation/domains/tag-tags.md`.

## 1. Overview

Tags are user-defined labels with a name and a color. Transactions and planned payments carry up to
three; budgets can be scoped by tags; spending statistics can group by tag.

## 2. Entities

### Tag

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| name | Name | text | yes | 1–30 characters; unique per user ignoring case and accents (BR-TAG-001) | — | user |
| color | Color | text | yes | `#RRGGBB` | — | user |

## 3. States

Tags have no lifecycle beyond creation and deletion.

## 4. Domain invariants

- BR-TAG-001 — Tag names are unique per user.
- BR-TAG-002 — Tags referenced by transactions that are not deleted, planned payments or budgets cannot be deleted.
- BR-TRX-006 — A record carries at most three distinct tags.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| TagRenamed | name changed | STA (tag groupings show the new name) |

## 6. Permissions

Each user's tags are private.

## 7. Functional requirements

### FR-TAG-001 — Create a tag

**Description:** The user creates a tag with a name and a color.

**Actor:** user · **Trigger:** creating a tag (from the tag list or while tagging)

**Preconditions**
- None.

**Main flow**
1. The user enters name and color.
2. The system validates (BR-TAG-001), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Duplicate or empty name** (BR-TAG-001): rejected.

**Postconditions**
- The tag can be attached.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30, unique | — | BR-TAG-001 |
| color | text | yes | `#RRGGBB` | — | BR-TAG-001 |

**Acceptance criteria**

- **AC-TAG-001-01 — Create (BR-TAG-001)**
  Given no tag "Trip"
  When the user creates "Trip" with color #1565C0 and confirms
  Then "Trip" exists with that color
- **AC-TAG-001-02 — Duplicate (BR-TAG-001)**
  Given a tag "Trip"
  When the user creates "trip"
  Then it is rejected
- **AC-TAG-001-03 — Color required (BR-TAG-001)**
  Given a new tag "Work"
  When the user saves without a color
  Then it is rejected
- **AC-TAG-001-04 — Confirmation (BR-XCT-010)**
  Given a new tag filled in
  When the user declines the confirmation
  Then no tag is created

- **AC-TAG-001-05 — Text follows the color (BR-XCT-016)**
  Given tags "Travel" in palette color `#F7DD7D` and "Work" in palette color `#4449C6`
  When the tags are shown on a transaction
  Then "Travel" is written in black and "Work" in white
- **AC-TAG-001-06 — Created where it is used (DEC-225)**
  Given a budget being created and no tag "Trip"
  When the user creates "Trip" from the budget's tags and confirms
  Then "Trip" exists, is chosen in the budget, and the rest of the form is as it was

**Edge cases**
- Created while tagging a transaction: once confirmed, it is attached to that transaction.

**Traceability:** FR-TAG-001 · BR-TAG-001, BR-XCT-010, BR-XCT-016 · DEC-067 · SRC L114

### FR-TAG-002 — List and search tags

**Description:** All tags, searchable while typing.

**Actor:** user · **Trigger:** opening the tag list

**Preconditions**
- None.

**Main flow**
1. The system lists tags by name.
2. The user searches (BR-XCT-012) or creates a new tag (FR-TAG-001).

**Alternative and error flows**
- **A1 — None**: an empty state offers to create one.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-TAG-002-01 — Search (BR-XCT-012)**
  Given tags "Trip", "Family" and "Work"
  When the user types "fam"
  Then only "Family" is listed
- **AC-TAG-002-02 — Alphabetical**
  Given tags "Work", "Family" and "Trip"
  When the list opens
  Then they appear as "Family", "Trip", "Work"

**Edge cases**
- None.

**Traceability:** FR-TAG-002 · BR-XCT-012 · SRC L114, L420

### FR-TAG-003 — Edit a tag

**Description:** Name and color can change.

**Actor:** user · **Trigger:** editing a tag

**Preconditions**
- None.

**Main flow**
1. The user changes name or color; the system validates (BR-TAG-001), asks to confirm and saves.

**Alternative and error flows**
- **A1 — Duplicate** (BR-TAG-001): rejected.

**Postconditions**
- Every record shows the new name and color.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name, color | as FR-TAG-001 | yes | as FR-TAG-001 | current | BR-TAG-001 |

**Acceptance criteria**

- **AC-TAG-003-01 — Rename (BR-TAG-001)**
  Given "Trip" attached to 4 expenses
  When the user renames it "Travel" and confirms
  Then the 4 expenses show "Travel"
- **AC-TAG-003-02 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then the tag is unchanged

**Edge cases**
- None.

**Traceability:** FR-TAG-003 · BR-TAG-001, BR-XCT-010 · SRC L420

### FR-TAG-004 — Delete a tag

**Description:** Only unreferenced tags can be deleted.

**Actor:** user · **Trigger:** deleting a tag

**Preconditions**
- None.

**Main flow**
1. The system checks references (BR-TAG-002); asks to confirm; deletes.

**Alternative and error flows**
- **A1 — In use** (BR-TAG-002): refused, naming what uses it.

**Postconditions**
- The tag no longer exists.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| tag | reference | yes | — | — | BR-TAG-002 |

**Acceptance criteria**

- **AC-TAG-004-01 — Delete unused (BR-TAG-002)**
  Given "Work" used nowhere
  When the user deletes it and confirms
  Then "Work" no longer exists
- **AC-TAG-004-02 — In use by a budget (BR-TAG-002)**
  Given "Trip" in the scope of a budget
  When the user tries to delete it
  Then it is refused, naming the budget
- **AC-TAG-004-03 — Confirmation (BR-XCT-010)**
  Given an unused tag
  When the user declines the confirmation
  Then it still exists
- **AC-TAG-004-04 — Only deleted transactions (BR-TAG-002)**
  Given "Trip" attached only to an expense that was deleted
  When the user deletes "Trip" and confirms
  Then "Trip" no longer exists and the deleted expense has no tags

**Edge cases**
- A tag used only by deleted transactions is not in use; those transactions lose it when it is deleted (DEC-096).

**Traceability:** FR-TAG-004 · BR-TAG-002, BR-XCT-010 · DEC-020, DEC-096 · SRC L420

### FR-TAG-005 — Attach and detach tags

**Description:** Transactions and planned payments carry up to three tags; detaching asks to confirm.

**Actor:** user · **Trigger:** tagging a record

**Preconditions**
- None.

**Main flow**
1. The user picks tags (BR-TRX-006).
2. Detaching a tag asks to confirm (BR-XCT-010).

**Alternative and error flows**
- **A1 — Fourth tag** (BR-TRX-006): not possible.

**Postconditions**
- Tag statistics and tag-scoped budgets update.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| tags | references | no | 0–3 distinct | none | BR-TRX-006 |

**Acceptance criteria**

- **AC-TAG-005-01 — Planned payment tags (BR-TRX-006)**
  Given a planned payment with 3 tags
  When the user tries to add a fourth
  Then it is not possible
- **AC-TAG-005-02 — Detach confirmed (BR-XCT-010)**
  Given an expense with tag "Trip"
  When the user detaches "Trip" and confirms
  Then the expense has no tags

**Edge cases**
- Tags of a planned payment are copied to the transaction created when an occurrence is confirmed.

**Traceability:** FR-TAG-005 · BR-TRX-006, BR-XCT-010 · SRC L114, L258
