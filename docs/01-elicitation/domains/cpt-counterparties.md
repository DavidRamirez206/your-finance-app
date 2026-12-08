# CPT — Counterparties

> Requirements catalog for the counterparties domain (payers and payees).
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The people the user registers to act as payers of income and payees of expenses, and their optional
link to another app user. Debts use the same registry (DBT).

## Functional requirements

### FR-CPT-001 — Register a counterparty

- **Statement:** The user can register a counterparty with a first name and last name and, optionally, the username of that person in the app, after confirming.
- **Source:** SRC L115
- **Status:** confirmed
- **Rules:** BR-CPT-001, BR-CPT-003, BR-XCT-010
- **Screen notes:** UI-CPT-001

### FR-CPT-002 — List, search and choose counterparties

- **Statement:** The user can see the registered counterparties, search them with results updating while typing, and choose one as payer or payee.
- **Source:** SRC L115, L237
- **Status:** confirmed
- **Rules:** BR-CPT-002, BR-XCT-012

### FR-CPT-003 — Edit a counterparty

- **Statement:** The user can edit a counterparty's names and linked username, after confirming.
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

- **Statement:** The user can link a counterparty to another app user by entering that user's exact username.
- **Source:** SRC L115; DEC-027
- **Status:** confirmed
- **Rules:** BR-AUT-008, BR-CPT-003

## Business rules

### BR-CPT-001 — Counterparty names

- **Rule:** First name and last name are required, 1–50 characters each with spaces counted.
- **On violation:** The counterparty is not saved.
- **Source:** SRC L115; DEC-023
- **Status:** assumed
- **Assumption:** Lengths are team proposals; both names being required is from the source.
- **Applies to:** FR-CPT-001, FR-CPT-003

### BR-CPT-002 — One registry for payers and payees

- **Rule:** Payers and payees come from the same registry; any counterparty can be payer of an income or payee of an expense.
- **On violation:** —
- **Source:** SRC L115
- **Status:** confirmed
- **Applies to:** FR-CPT-002

### BR-CPT-003 — Linking by username

- **Rule:** A username can be saved only if it exactly matches an existing user other than the current one. The link reveals no data of the other user. The link does not share any of the user's data with the other user.
- **On violation:** The link is refused with a generic message that does not confirm or deny other details.
- **Source:** DEC-027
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
