# CPT — Counterparties: specification

> Detailed specification of the counterparties domain.
> Requirements: `../01-elicitation/domains/cpt-counterparties.md`.

## 1. Overview

Counterparties are people the user registers; they act as payer of an income, payee of an expense, or
the other party of a debt. A counterparty can be linked to a friend who uses the app (DEC-108), which
reveals nothing about that user beyond their public profile.

## 2. Entities

### Counterparty

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| firstName | First name | text | yes | 1–50 characters (BR-CPT-001) | — | user |
| lastName | Last name | text | no | up to 50 characters, only for a person (BR-CPT-001) | none | user |
| linkedUser | Linked app user | reference | no | a current friend, not the owner (BR-CPT-003) | none | user |

Two counterparties may have the same names (homonyms are allowed).

## 3. States

No lifecycle beyond creation, edit and deletion.

## 4. Domain invariants

- BR-CPT-002 — One registry for payers, payees and debt parties.
- BR-CPT-003 — A link never exposes the other user's data, nor the owner's data to them.
- BR-CPT-004 — Referenced counterparties cannot be deleted.

## 5. Events and notifications

None.

## 6. Permissions

Each user's counterparties are private; a linked user is not told they were linked.

## 7. Functional requirements

### FR-CPT-001 — Register a counterparty

**Description:** The name and, optionally, a last name and a username to link.

**Actor:** user · **Trigger:** registering from the list or while choosing a payer or payee

**Preconditions**
- Linking a username needs connectivity (BR-XCT-009); registering without username works offline.

**Main flow**
1. The user enters the name and, optionally, the last name and a username.
2. The system validates (BR-CPT-001, BR-CPT-003), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Username not found** (BR-CPT-003): generic message; the counterparty can be saved without it.

**Postconditions**
- The counterparty can be chosen as payer, payee or debt party.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| firstName | text | yes | 1–50 | — | BR-CPT-001 |
| lastName | text | no | up to 50 | none | BR-CPT-001 |
| username | text | no | existing user, exact | none | BR-CPT-003 |

**Acceptance criteria**

- **AC-CPT-001-01 — Register (BR-CPT-001)**
  Given a user recording an expense
  When they register "Ana" "Pérez" and confirm
  Then "Ana Pérez" is set as payee
- **AC-CPT-001-02 — Without a last name (BR-CPT-001, DEC-288)**
  Given a user recording an expense
  When they register the person "Ana" with no last name and confirm
  Then "Ana" is set as payee; without a name it is refused
- **Withdrawn: AC-CPT-001-03** — Unknown username (DEC-108: a counterparty links a friend chosen from the friends list, never a typed username)
- **AC-CPT-001-05 — A company (BR-CPT-001)**
  Given a user recording an expense
  When they register the company "Éxito" and confirm
  Then "Éxito" is set as payee, with no last name asked for
- **AC-CPT-001-04 — Confirmation (BR-XCT-010)**
  Given a counterparty filled in
  When the user declines the confirmation
  Then nothing is saved

**Edge cases**
- The owner's own username cannot be linked.

**Traceability:** FR-CPT-001 · BR-CPT-001, BR-CPT-003, BR-XCT-010 · DEC-027 · SRC L115

### FR-CPT-002 — List, search and choose counterparties

**Description:** One searchable registry for payers and payees.

**Actor:** user · **Trigger:** choosing a payer or payee; opening the list

**Preconditions**
- None.

**Main flow**
1. The system lists all counterparties by last and first name (BR-CPT-002).
2. The user searches (BR-XCT-012) and picks one.

**Alternative and error flows**
- **A1 — Not found**: the user registers one (FR-CPT-001).

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-CPT-002-01 — Same registry for both roles (BR-CPT-002)**
  Given "Ana Pérez" chosen as payee of an expense
  When the user records an income and chooses the payer
  Then "Ana Pérez" is offered
- **AC-CPT-002-02 — Search by name (BR-XCT-012)**
  Given "Ana Pérez" and "Luis Ana"
  When the user searches "ana", and then "ana luis"
  Then both are listed the first time and only "Luis Ana" the second
- **AC-CPT-002-03 — A person, a company or a bank (BR-CPT-002)**
  Given the person "Luis", the company "Corner shop" and the bank "First bank"
  When the user chooses whom a movement or a planned payment is with
  Then the three are offered, each saying what it is, and a new company can be created and stays chosen; a debt offers people and companies

**Edge cases**
- None.

**Traceability:** FR-CPT-002 · BR-CPT-002, BR-XCT-012 · SRC L115, L237

### FR-CPT-003 — Edit a counterparty

**Description:** Names and link can change.

**Actor:** user · **Trigger:** editing

**Preconditions**
- None.

**Main flow**
1. The user changes names or the username; the system validates (BR-CPT-001, BR-CPT-003), asks to confirm and saves.

**Alternative and error flows**
- **A1 — Invalid** (BR-CPT-001, BR-CPT-003): rejected.

**Postconditions**
- Records show the new name.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| firstName, lastName, username | as FR-CPT-001 | — | — | current | BR-CPT-001, BR-CPT-003 |

**Acceptance criteria**

- **AC-CPT-003-01 — Rename (BR-CPT-001)**
  Given "Ana Pérez" payee of 3 expenses
  When the user renames her "Ana María Pérez" and confirms
  Then the 3 expenses show "Ana María Pérez"
- **AC-CPT-003-02 — Remove link (BR-CPT-003)**
  Given "Ana Pérez" linked to a user
  When the user clears the username and confirms
  Then the counterparty has no link
- **AC-CPT-003-04 — From person to company (BR-CPT-001)**
  Given "Netflix Colombia" registered as a person
  When the user makes it the company "Netflix" and confirms
  Then its records show "Netflix"; one linked to a friend is refused
- **AC-CPT-003-03 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes

**Edge cases**
- None.

**Assumptions**
- Editing is a team proposal.

**Traceability:** FR-CPT-003 · BR-CPT-001, BR-CPT-003, BR-XCT-010 · SRC L115

### FR-CPT-004 — Delete a counterparty

**Description:** Only unreferenced counterparties can be deleted.

**Actor:** user · **Trigger:** deleting

**Preconditions**
- None.

**Main flow**
1. The system checks references (BR-CPT-004); asks to confirm; deletes.

**Alternative and error flows**
- **A1 — In use** (BR-CPT-004): refused, naming what references it.

**Postconditions**
- The counterparty no longer exists.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| counterparty | reference | yes | — | — | BR-CPT-004 |

**Acceptance criteria**

- **AC-CPT-004-01 — Delete unused (BR-CPT-004)**
  Given "Luis Gómez" used nowhere
  When the user deletes him and confirms
  Then he no longer exists
- **AC-CPT-004-02 — Debt party (BR-CPT-004)**
  Given "Ana Pérez" party of a closed debt
  When the user tries to delete her
  Then it is refused, naming the debt
- **AC-CPT-004-03 — Confirmation (BR-XCT-010)**
  Given an unused counterparty
  When the user declines the confirmation
  Then it still exists
- **AC-CPT-004-04 — Only deleted transactions (BR-CPT-004)**
  Given "Luis Gómez" referenced only by a deleted expense
  When the user deletes him and confirms
  Then he no longer exists and the deleted expense keeps no counterparty

**Edge cases**
- None.

**Assumptions**
- Extends the "in use" rule to counterparties.

**Traceability:** FR-CPT-004 · BR-CPT-004, BR-XCT-010 · DEC-020

### FR-CPT-005 — Link a counterparty to an app user

**Description:** Choosing a friend links a counterparty to a user; nothing is revealed or shared (DEC-108; until then, by exact username).

**Actor:** user · **Trigger:** choosing a friend

**Preconditions**
- Connectivity.

**Main flow**
1. The user chooses one of their friends (BR-AUT-008).
2. The server checks the friendship (BR-CPT-003) and stores the link.

**Alternative and error flows**
- **A1 — Not a friend any more** (BR-CPT-003): refused.

**Postconditions**
- The link enables future features (for example group splits); it shares nothing by itself.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| friend | user | yes | a current friend | — | BR-AUT-008, BR-CPT-003 |

**Acceptance criteria**

- **Withdrawn: AC-CPT-005-01 — No suggestions** (DEC-108: users are now found through the user search and linked by choosing a friend).
- **AC-CPT-005-03 — Only friends (BR-CPT-003)**
  Given Luis is Ana's friend and Marta is not
  When Ana links her counterparty "Luis G." to a user
  Then Luis is offered and Marta is not; a request naming Marta is refused
- **AC-CPT-005-02 — Nothing revealed (BR-CPT-003)**
  Given a successful link to "ana.p"
  When the user looks at the counterparty
  Then only the names they entered and the username are shown, nothing from "ana.p"'s profile

**Edge cases**
- The linked user changing their username keeps the link (it is by user, not by text).

**Traceability:** FR-CPT-005 · BR-AUT-008, BR-CPT-003 · DEC-027, DEC-108 · SRC L115
