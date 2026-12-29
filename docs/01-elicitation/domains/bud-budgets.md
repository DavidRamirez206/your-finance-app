# BUD — Budgets

> Requirements catalog for the budgets domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Spending budgets: definition, scope, periods, progress and alerts. Their place on the home is in HOM.

## Functional requirements

### FR-BUD-001 — Create a budget

- **Statement:** The user can create a budget with name, description, period, amount, currency, a scope of categories, accounts and tags, and the two alerts, after confirming.
- **Source:** SRC L136-160; DEC-038
- **Status:** confirmed
- **Rules:** BR-BUD-001, BR-BUD-002, BR-BUD-003, BR-XCT-010
- **Screen notes:** UI-BUD-001
- **Depends on:** FR-XCT-001, FR-CUR-002

### FR-BUD-002 — List budgets

- **Statement:** The user can see all budgets with their progress, or a welcome message when there are none.
- **Source:** SRC L136, L262
- **Status:** confirmed
- **Screen notes:** UI-HOM-006

### FR-BUD-003 — Budget progress

- **Statement:** For the current period of each budget, the system shall show the amount spent, the amount left and the percentage used.
- **Source:** SRC L136-160
- **Status:** assumed
- **Assumption:** The source defines budgets and their alerts but not what is shown; progress is the minimum needed for the alerts to make sense.
- **Rules:** BR-BUD-004, BR-BUD-005

### FR-BUD-004 — Edit a budget

- **Statement:** The user can edit any field of a budget, after confirming; progress is recalculated.
- **Source:** SRC L262
- **Status:** assumed
- **Assumption:** The source mentions a budgets screen without describing editing.
- **Rules:** BR-BUD-001, BR-XCT-010

### FR-BUD-005 — Delete a budget

- **Statement:** The user can delete a budget, after confirming.
- **Source:** SRC L262
- **Status:** assumed
- **Assumption:** As FR-BUD-004.
- **Rules:** BR-XCT-010

### FR-BUD-006 — Tendency-to-exceed alert

- **Statement:** When turned on, the system shall notify the user when the projected spending of the current period exceeds the budget amount.
- **Source:** SRC L159; DEC-038
- **Status:** confirmed
- **Rules:** BR-BUD-006, BR-BUD-008
- **Depends on:** FR-NOT-003

### FR-BUD-007 — Exceeded alert

- **Statement:** When turned on, the system shall notify the user when the spending of the current period exceeds the budget amount.
- **Source:** SRC L160
- **Status:** confirmed
- **Rules:** BR-BUD-007, BR-BUD-008
- **Depends on:** FR-NOT-003

### FR-BUD-008 — Share a kept budget

- **Statement:** The user can share as an image an achievement card of a budget whose period ended without being exceeded.
- **Source:** DEC-211, DEC-290
- **Status:** assumed
- **Rules:** BR-XCT-011

## Business rules

### BR-BUD-001 — Required data and limits

- **Rule:** Name (1–30 characters), period, amount (0.01 to 999,999,999.99) and currency are required. Description (up to 500 characters) and scope are optional. Both alerts are off by default.
- **On violation:** The budget is not saved.
- **Source:** SRC L141-160; DEC-007, DEC-023
- **Status:** assumed
- **Assumption:** Optional fields, lengths and alert defaults are team proposals.
- **Applies to:** FR-BUD-001, FR-BUD-004

### BR-BUD-002 — Periods

- **Rule:** Period is weekly (weeks start on Monday), monthly (months start on the month start day), yearly (from January 1) or one-time (start and end dates, start ≤ end). A recurring budget restarts at every new period.
- **On violation:** The budget is not saved.
- **Source:** SRC L143; DEC-022, DEC-038
- **Status:** confirmed
- **Applies to:** FR-BUD-001

### BR-BUD-003 — Scope

- **Rule:** A budget counts expenses that match every filled dimension: category (any of the chosen categories or subcategories; choosing a category includes its subcategories), account (any of the chosen accounts) and tag (any of the chosen tags). An empty dimension does not restrict.
- **On violation:** —
- **Source:** SRC L150-154
- **Status:** assumed
- **Assumption:** The source names the three dimensions without saying how they combine.
- **Applies to:** FR-BUD-001, FR-BUD-003

### BR-BUD-004 — What counts as spending

- **Rule:** Only non-deleted expenses count, including interest from installments. Transfers and debt transactions never count. Expenses on accounts excluded from statistics do not count. Of an expense with refunds or cashback counts what did not come back (BR-TRX-031).
- **On violation:** —
- **Source:** SRC L193; DEC-035
- **Status:** assumed
- **Assumption:** Excluding transfers and debts follows decided rules; excluding accounts excluded from statistics is a team proposal.
- **Applies to:** FR-BUD-003

### BR-BUD-005 — Currency

- **Rule:** Expenses in another currency are converted to the budget's currency with the rate of each transaction's date. An expense typed in the budget's currency (BR-TRX-027) counts exactly as typed.
- **On violation:** —
- **Source:** DEC-038, DEC-227
- **Status:** confirmed
- **Applies to:** FR-BUD-003

### BR-BUD-006 — Projected spending

- **Rule:** projected = spent so far ÷ elapsed days of the period × total days of the period. The alert condition is projected > amount and elapsed days ≥ 20% of total days.
- **On violation:** —
- **Source:** SRC L159; DEC-038
- **Status:** confirmed
- **Applies to:** FR-BUD-006

### BR-BUD-007 — Exceeded

- **Rule:** A budget is exceeded when spent > amount in the current period.
- **On violation:** —
- **Source:** SRC L160
- **Status:** confirmed
- **Applies to:** FR-BUD-007

### BR-BUD-008 — One alert of each kind per period

- **Rule:** Each alert fires at most once per budget period. If spending drops back (for example after deleting an expense) and rises again, it can fire once more. An alert turned on while its condition is already true does not notify: it stays fired until the condition stops holding (BR-NOT-006).
- **On violation:** —
- **Source:** SRC L158-160; DEC-075, DEC-086
- **Status:** assumed
- **Assumption:** Team proposal to avoid repeated notifications.
- **Applies to:** FR-BUD-006, FR-BUD-007

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-SET-004 | Settings | Month start day. |
| BR-DBT-002 | Debts | Debts are not spending. |
| BR-TRX-014 | Transactions | Reclassifying updates budgets. |
| FR-HOM-001 | Home | Budgets shown on the home. |
