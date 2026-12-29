# CPT — Counterparties

> Requirements catalog for the counterparties domain (payers and payees).
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The people and companies the user registers to act as payers of income and payees of expenses, and their optional
link to another app user. Debts use the same registry (DBT).

## Functional requirements

### FR-CPT-001 — Register a counterparty

- **Statement:** The user can register a person, with a first name and, optionally, a last name, or a company, with its name, and, for a person, optionally, the username of that person in the app, after confirming.
- **Source:** SRC L115; DEC-260
- **Status:** confirmed
- **Rules:** BR-CPT-001, BR-CPT-003, BR-XCT-010
- **Screen notes:** UI-CPT-001

### FR-CPT-002 — List, search and choose counterparties

- **Statement:** The user can see the registered counterparties, search them with results updating while typing, and choose one as payer or payee.
- **Source:** SRC L115, L237
- **Status:** confirmed
- **Rules:** BR-CPT-002, BR-XCT-012

### FR-CPT-003 — Edit a counterparty

- **Statement:** The user can edit a counterparty's names, whether it is a person or a company, and its linked username, after confirming.
- **Source:** SRC L115
- **Status:** assumed
- **Assumption:** The source describes creation only; editing is a team proposal.
- **Rules:** BR-CPT-001, BR-CPT-003, BR-XCT-010

### FR-CPT-004 — Delete a counterparty

- **Statement:** The user can delete a counterparty that nothing references, after confirming.
- **Source:** DEC-020
- **Status:** assumed
- **Assumption:** Extends the "in use cannot be deleted" decision to counterparties.
- **Rules:** BR-CPT-004, BR-XCT-010

### FR-CPT-005 — Link a counterparty to an app user

- **Statement:** The user can link a counterparty to another app user by choosing one of their friends.
- **Source:** SRC L115; DEC-027, DEC-108
- **Status:** confirmed
- **Rules:** BR-AUT-008, BR-CPT-003

## Business rules

### BR-CPT-001 — Counterparty names

- **Rule:** A person has a first name, required, and a last name, optional; a company has only its name, as a bank does (DEC-172). The name has 1–50 characters and the last name up to 50, with spaces counted. Whoever has no last name is listed by the name. A person can become a company and the other way round, except one linked to a friend, who is a person.
- **On violation:** The counterparty is not saved.
- **Source:** SRC L115; DEC-023, DEC-260, DEC-288
- **Status:** assumed
- **Assumption:** Lengths are team proposals.
- **Applies to:** FR-CPT-001, FR-CPT-003

### BR-CPT-002 — One registry for payers and payees

- **Rule:** Payers and payees come from the same registry; any counterparty, whether a person, a company or a bank, can be payer of an income or payee of an expense, recorded or planned.
- **Note:** a debt is with a person or a company; a bank lends through a bank loan (DEC-172); an expense is split among people.
- **On violation:** —
- **Source:** SRC L115; DEC-277
- **Status:** confirmed
- **Applies to:** FR-CPT-002

### BR-CPT-003 — Linking by username

- **Rule:** A counterparty can be linked only to a current friend of the user (BR-SHR-003). The link reveals nothing of the other user beyond their public profile, and shares none of the user's data with them. Ending the friendship keeps the link.
- **On violation:** The link is refused.
- **Source:** DEC-027, DEC-108
- **Status:** confirmed
- **Applies to:** FR-CPT-001, FR-CPT-003, FR-CPT-005

### BR-CPT-004 — Counterparties in use cannot be deleted

- **Rule:** A counterparty cannot be deleted while a transaction, planned payment or debt that is not deleted references it. Deleted transactions that reference a deleted counterparty keep no counterparty.
- **On violation:** Deletion is refused, naming what references it.
- **Source:** DEC-020, DEC-093
- **Status:** confirmed
- **Applies to:** FR-CPT-004

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-027 | Usernames cannot be used to discover users or their data. | privacy |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-AUT-008 | Authentication | Usernames only link users. |
| BR-DBT-007 | Debts | Debts name a counterparty. |
