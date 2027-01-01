# GOL — Goals

> Requirements catalog for the goals domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Savings goals: definition, linked accounts and pockets, progress and notifications. Their place on the home
is in HOM.

## Functional requirements

### FR-GOL-001 — Create a goal

- **Statement:** The user can create a goal with name, description, target amount, currency, amount already saved, desired date, color, icon and linked savings accounts, general accounts or pockets, after confirming.
- **Source:** SRC L162-172; DEC-025, DEC-253, DEC-330
- **Status:** confirmed
- **Rules:** BR-GOL-001, BR-GOL-002, BR-GOL-009, BR-GOL-004, BR-XCT-010
- **Screen notes:** UI-GOL-001

### FR-GOL-002 — List goals

- **Statement:** The user can see all goals with their progress, or a welcome message when there are none.
- **Source:** SRC L136, L263
- **Status:** confirmed
- **Screen notes:** UI-HOM-006

### FR-GOL-003 — Goal progress

- **Statement:** The system shall show, for each goal, the amount already saved, the amount left and the percentage reached.
- **Source:** SRC L169; DEC-025
- **Status:** confirmed
- **Rules:** BR-GOL-003, BR-CUR-008

### FR-GOL-004 — Edit a goal

- **Statement:** The user can edit any field of a goal, after confirming.
- **Source:** SRC L263
- **Status:** assumed
- **Assumption:** The source mentions a goals screen without describing editing.
- **Rules:** BR-GOL-001, BR-GOL-002, BR-XCT-010

### FR-GOL-005 — Delete a goal

- **Statement:** The user can delete a goal, after confirming; linked accounts are released and not modified.
- **Source:** SRC L263
- **Status:** assumed
- **Assumption:** As FR-GOL-004.
- **Rules:** BR-XCT-010

### FR-GOL-006 — Goal notifications

- **Statement:** The system shall notify the user when a goal reaches half of its target amount and when it reaches all of it.
- **Source:** SRC L178; DEC-318
- **Status:** assumed
- **Assumption:** The source lists goal notifications without naming events; reaching the target is the obvious one, and half of it is a proposal of the team.
- **Depends on:** FR-NOT-003
- **Rules:** BR-GOL-010

### FR-GOL-007 — Shared goal

- **Statement:** The owner of a joint savings or general account can set a shared goal on it, visible to every member of the account.
- **Source:** DEC-112, DEC-105, DEC-330
- **Status:** confirmed
- **Rules:** BR-GOL-005, BR-GOL-006, BR-GOL-002

### FR-GOL-008 — Contributions to a shared goal

- **Statement:** The system shall show every member of a shared goal its total and the contribution of each member.
- **Source:** DEC-112
- **Status:** confirmed
- **Rules:** BR-GOL-005, BR-SHR-007

### FR-GOL-009 — Create a savings challenge

- **Statement:** The user can create a savings challenge with a name, an end date and one of their goals, and invite 1 to 9 friends, after confirming.
- **Source:** DEC-208, DEC-210
- **Status:** assumed
- **Rules:** BR-GOL-007, BR-SHR-001 to BR-SHR-003

### FR-GOL-010 — Join or leave a savings challenge

- **Statement:** The user can accept an invitation to a challenge choosing one of their goals, decline it, or leave a challenge; the creator can rename or cancel it.
- **Source:** DEC-210
- **Status:** assumed
- **Rules:** BR-GOL-007

### FR-GOL-011 — Challenge standings

- **Statement:** The system shall show everyone in a challenge each person's name, photo and percentage saved since they joined of what they were missing, from highest to lowest, and close the challenge on its end date notifying everyone of the result.
- **Source:** DEC-210, DEC-242
- **Status:** assumed
- **Rules:** BR-GOL-008

### FR-GOL-012 — Share a reached goal

- **Statement:** The user can share as an image an achievement card of a goal that reached its target.
- **Source:** DEC-211
- **Status:** assumed
- **Rules:** BR-XCT-011

## Business rules

### BR-GOL-001 — Required data and limits

- **Rule:** Name (1–30 characters), target amount (0.01 to 999,999,999.99), currency, desired date, color and icon are required. Description (up to 500 characters) is optional. Amount already saved defaults to 0.00.
- **On violation:** The goal is not saved.
- **Source:** SRC L164-172; DEC-007, DEC-023, DEC-025
- **Status:** assumed
- **Assumption:** Optional fields and lengths are team proposals.
- **Applies to:** FR-GOL-001, FR-GOL-004

### BR-GOL-002 — Linked accounts

- **Rule:** Only savings and general accounts can be linked to a goal, any number of them; an account can be linked to at most one goal.
- **On violation:** Accounts that do not qualify are not offered.
- **Source:** DEC-025, DEC-330
- **Status:** confirmed
- **Applies to:** FR-GOL-001, FR-GOL-004

### BR-GOL-003 — Amount already saved

- **Rule:** With linked accounts or pockets, the amount already saved is the sum of their balances and of what the pockets hold, converted to the goal's currency with the latest rate (BR-CUR-006) and cannot be typed. Without them, the user enters it (default 0.00).
- **On violation:** —
- **Source:** SRC L169; DEC-025, DEC-047, DEC-051
- **Status:** confirmed
- **Applies to:** FR-GOL-003

### BR-GOL-004 — Desired date

- **Rule:** The desired date must be later than the day the goal is created or edited.
- **On violation:** The date is rejected.
- **Source:** SRC L170
- **Status:** assumed
- **Assumption:** A goal in the past makes no sense; the source sets no bound.
- **Applies to:** FR-GOL-001

### BR-GOL-005 — Progress of a shared goal

- **Rule:** A shared goal is linked to exactly one joint account (of savings or general type, BR-GOL-002); its amount saved is that account's balance converted to the goal's currency (BR-GOL-003). Contributing is a transfer into the joint account (BR-ACC-019, BR-ACC-020). A member's contribution is BR-SHR-007; the contributions of a member who left or deleted their data keep counting, under their name or "Deleted user".
- **On violation:** —
- **Source:** DEC-112
- **Status:** confirmed
- **Applies to:** FR-GOL-007, FR-GOL-008

### BR-GOL-006 — Who changes a shared goal

- **Rule:** Only the owner of the joint account changes or deletes a shared goal; every member is told of the change. Reaching the target notifies every member (FR-GOL-006).
- **On violation:** The change is not offered.
- **Source:** DEC-112
- **Status:** confirmed
- **Applies to:** FR-GOL-007

### BR-GOL-007 — Savings challenges

- **Rule:** Name 1 to 30 characters; end date from 7 days to 12 months after the day it is created; 2 to 10 people counting the creator, invited among friends (ADR-0030, kind "challenge"). Each person takes part with one of their own goals not reached; a goal is in at most one open challenge. Only the creator renames or cancels it, while it is open; any other person leaves it; deleting the goal leaves an open challenge, and a creator who leaves this way hands it to the person who joined earliest (BR-SHR-004). An invitation to a challenge is accepted only with a goal. Every challenge action needs a connection.
- **On violation:** the action is refused and the reason is shown.
- **Source:** DEC-210
- **Status:** assumed
- **Applies to:** FR-GOL-009, FR-GOL-010

### BR-GOL-008 — Standings of a challenge

- **Rule:** A person's progress is what their goal (BR-GOL-003) has gained since they joined, as a percentage of what was missing at that moment, rounded down to a whole number, from 0 to 100; only a reached goal is 100. A change of the target is taken into account from then on. Amounts, the starting point and goal names are never shown to the others. Once the end date is over (the first day after it) the percentages are kept as they were; the highest wins and ties share the place (1, 1, 3).
- **On violation:** —
- **Source:** DEC-210, DEC-242
- **Status:** assumed
- **Applies to:** FR-GOL-011

### BR-GOL-009 — Pockets of a goal

- **Rule:** A goal can save in any number of pockets, and a pocket saves for at most one goal. A pocket and its account are never linked at once, to the same goal or to different ones: the same money would count twice.
- **On violation:** The goal is not saved, and what cannot be linked is not offered.
- **Source:** DEC-253
- **Status:** confirmed
- **Applies to:** FR-GOL-001, FR-GOL-004

### BR-GOL-010 — Half of a goal

- **Rule:** A goal is told once, the first time that a change makes what it saves (BR-GOL-003) pass from less than half of its target to half or more. A goal created with half or more is not told of it, then or later. A change that reaches the target tells only that, and half is no longer told. In a shared goal every member is told, as when it is reached (BR-GOL-006).
- **On violation:** —
- **Source:** DEC-318
- **Status:** assumed
- **Assumption:** A proposal of the team for more varied notifications.
- **Applies to:** FR-GOL-006

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-ACC-002 | Accounts | Savings and general account types. |
| FR-CUR-006 | Currencies | Conversion to the goal currency. |
| FR-HOM-001 | Home | Goals shown on the home. |
