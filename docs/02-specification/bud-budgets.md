# BUD — Budgets: specification

> Detailed specification of the budgets domain.
> Requirements: `../01-elicitation/domains/bud-budgets.md`.

## 1. Overview

A budget limits spending for a period, optionally scoped by categories, accounts and tags. The system
tracks spending in the current period and warns when the pace projects an overrun and when the budget
is exceeded.

Depends on: TRX (expenses), CAT, TAG, ACC, CUR, SET (month start day), NOT. Shown in HOM.

## 2. Entities

### Budget

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| name | Name | text | yes | 1–30 | — | user |
| description | Description | text | no | ≤ 500 | empty | user |
| period | weekly, monthly, yearly, one-time | enum | yes | BR-BUD-002 | — | user |
| startDate / endDate | Dates of a one-time budget | dates | one-time | start ≤ end | — | user |
| amount | Limit | money | yes | 0.01–999,999,999.99 | — | user |
| currency | Currency | currency code | yes | user's currencies | local currency | user |
| categories | Category scope | references | no | expense categories/subcategories | all | user |
| accounts | Account scope | references | no | — | all | user |
| tags | Tag scope | references | no | — | all | user |
| tendencyAlert | Tendency-to-exceed alert on | boolean | yes | — | false | user |
| exceededAlert | Exceeded alert on | boolean | yes | — | false | user |

### Budget period state (derived per period)

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| spent | Expenses counted in the period | money | yes | BR-BUD-003, BR-BUD-004, BR-BUD-005 | 0.00 | system |
| tendencyFired / exceededFired | Alert already sent this period | boolean | yes | BR-BUD-008 | false | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> OnTrack: period starts
    OnTrack --> AtRisk: projected > amount and ≥ 20% elapsed
    AtRisk --> OnTrack: projection falls back
    OnTrack --> Exceeded: spent > amount
    AtRisk --> Exceeded: spent > amount
    Exceeded --> AtRisk: spent ≤ amount again (expense deleted or reclassified)
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| OnTrack | AtRisk | spending change or new day | BR-BUD-006 | tendency notification if on and not yet fired (BR-BUD-008) |
| any | Exceeded | spending change | BR-BUD-007 | exceeded notification if on and not yet fired |
| Exceeded / AtRisk | lower state | spending drops | — | the corresponding alert can fire once more |

A new period resets the state to OnTrack and both alerts to not fired.

## 4. Domain invariants

- BR-BUD-004 — Only non-deleted expenses count; transfers and debts never count.
- BR-BUD-008 — Each alert fires at most once per period unless spending drops back below its condition; an alert turned on while its condition holds stays fired without notifying (BR-NOT-006).

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| BudgetAtRisk | tendency condition becomes true | NOT (budgets type) |
| BudgetExceeded | spent > amount | NOT (budgets type) |

## 6. Permissions

Private to the owner (group budgets come with the later group sharing release).

## 7. Functional requirements

### FR-BUD-001 — Create a budget

**Description:** Name, period, amount, currency, optional scope and alerts.

**Actor:** user · **Trigger:** creating a budget

**Preconditions**
- None.

**Main flow**
1. The user fills the fields (amount via FR-XCT-001).
2. The system validates (BR-BUD-001, BR-BUD-002, BR-BUD-003), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Invalid field**: rejected.

**Postconditions**
- The current period's spending is computed immediately, including expenses already recorded in it.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 | — | BR-BUD-001 |
| period | enum | yes | weekly, monthly, yearly, one-time | — | BR-BUD-002 |
| amount | money | yes | 0.01–999,999,999.99 | — | BR-BUD-001 |
| currency | currency code | yes | user's currencies | local | BR-BUD-001 |
| scope | references | no | expense categories, accounts, tags | all | BR-BUD-003 |

**Acceptance criteria**

- **AC-BUD-001-01 — Create monthly budget (BR-BUD-001)**
  Given March expenses so far of 150,000.00 in "Groceries"
  When the user creates "Food" monthly, 800,000.00 COP, categories "Food & drinks", and confirms
  Then "Food" shows 150,000.00 spent of 800,000.00
- **AC-BUD-001-02 — No "none" period (BR-BUD-002)**
  Given a new budget
  When the user chooses the period
  Then exactly weekly, monthly, yearly and one-time are offered
- **AC-BUD-001-03 — One-time dates (BR-BUD-002)**
  Given a one-time budget
  When start is 2026-06-10 and end 2026-06-01
  Then it is rejected
- **AC-BUD-001-04 — Scope combination (BR-BUD-003)**
  Given a budget scoped to category "Food & drinks" and account "Wallet"
  When an expense in "Groceries" from "Checking" and one in "Groceries" from "Wallet" are recorded
  Then only the "Wallet" expense counts
- **AC-BUD-001-05 — Amount required (BR-BUD-001)**
  Given a new budget
  When the amount is 0.00
  Then it is rejected
- **AC-BUD-001-06 — Confirmation (BR-XCT-010)**
  Given a budget filled in
  When the user declines the confirmation
  Then nothing is created

**Edge cases**
- Monthly budgets follow the month start day: with start day 15, the March budget runs 2026-03-15 to 2026-04-14.

**Traceability:** FR-BUD-001 · BR-BUD-001, BR-BUD-002, BR-BUD-003, BR-XCT-010 · DEC-022, DEC-038 · SRC L136-160

### FR-BUD-002 — List budgets

**Description:** All budgets with progress, or a welcome message.

**Actor:** user · **Trigger:** opening budgets or the home's budgets section

**Preconditions**
- None.

**Main flow**
1. The system lists budgets with spent, amount and percentage for the current period, exceeded ones first.

**Alternative and error flows**
- **A1 — None**: a welcome message explains budgets and offers to create one.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-BUD-002-01 — Welcome message**
  Given a user without budgets
  When they open the budgets section of the home
  Then a welcome message invites them to create one
- **AC-BUD-002-02 — Exceeded first**
  Given budgets "Food" at 50% and "Fun" at 120%
  When the list opens
  Then "Fun" is first

**Edge cases**
- One-time budgets whose end date passed are shown as finished, after active ones.

**Traceability:** FR-BUD-002 · SRC L136, L262

### FR-BUD-003 — Budget progress

**Description:** Spent, left and percentage for the current period.

**Actor:** system · **Trigger:** any change in counted expenses; new day

**Preconditions**
- None.

**Main flow**
1. The system adds the matching expenses of the current period (BR-BUD-004), converted to the budget currency with each transaction date's rate; one typed in the budget's currency counts exactly as typed (BR-BUD-005).
2. It shows spent, left (amount − spent, negative when over) and percentage.

**Alternative and error flows**
- None.

**Postconditions**
- Progress is always consistent with current data, including reclassifications (BR-TRX-014).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-BUD-004, BR-BUD-005 |

**Acceptance criteria**

- **AC-BUD-003-01 — Transfers and debts excluded (BR-BUD-004)**
  Given an unscoped monthly budget and in March: an expense of 100,000.00, a transfer of 500,000.00 and a loan to a friend of 200,000.00
  When progress is computed
  Then spent is 100,000.00
- **AC-BUD-003-02 — Interest counts (BR-BUD-004)**
  Given an unscoped budget and a confirmed installment with 24,000.00 interest in March
  When progress is computed
  Then the 24,000.00 counts and the principal does not
- **AC-BUD-003-03 — Currency conversion (BR-BUD-005)**
  Given a COP budget and an expense of 20.00 USD on 2026-03-05 when 1 USD = 4,000.00
  When progress is computed
  Then it adds 80,000.00 COP
- **AC-BUD-003-04 — Excluded account (BR-BUD-004)**
  Given an expense from an account excluded from statistics
  When an unscoped budget's progress is computed
  Then it does not count
- **AC-BUD-003-05 — Typed in the budget's currency (BR-BUD-005, BR-TRX-027)**
  Given a COP budget of 13,000.00 and an expense of 13,000.00 COP from a USD account, recorded there as 3.17 USD
  When progress is computed
  Then it adds 13,000.00 COP: the budget is reached and not exceeded

**Edge cases**
- Deleted expenses stop counting immediately.

**Assumptions**
- What is shown, and excluding accounts excluded from statistics, are team proposals.

**Traceability:** FR-BUD-003 · BR-BUD-004, BR-BUD-005, BR-TRX-027 · DEC-035, DEC-038, DEC-227

### FR-BUD-004 — Edit a budget

**Description:** Any field can change; progress is recalculated.

**Actor:** user · **Trigger:** editing

**Preconditions**
- None.

**Main flow**
1. The user changes fields; the system validates (BR-BUD-001), asks to confirm (BR-XCT-010), saves and recalculates the current period.

**Alternative and error flows**
- **A1 — Invalid**: rejected.

**Postconditions**
- Alert states are re-evaluated; an alert already fired this period does not fire again unless its condition went false.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| fields of FR-BUD-001 | — | — | same | current | BR-BUD-001 |

**Acceptance criteria**

- **AC-BUD-004-01 — Raise the amount (BR-BUD-001)**
  Given "Food" 800,000.00 with 900,000.00 spent
  When the user changes the amount to 1,000,000.00 and confirms
  Then "Food" is no longer exceeded
- **AC-BUD-004-02 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes

**Edge cases**
- Changing the period starts the new period type from the current date's period.

**Assumptions**
- Editing is a team proposal.

**Traceability:** FR-BUD-004 · BR-BUD-001, BR-XCT-010 · SRC L262

### FR-BUD-005 — Delete a budget

**Description:** A budget can be deleted; expenses are not affected.

**Actor:** user · **Trigger:** deleting

**Preconditions**
- None.

**Main flow**
1. The system asks to confirm (BR-XCT-010); the budget is deleted.

**Alternative and error flows**
- None.

**Postconditions**
- Categories and tags in its scope are no longer referenced by it.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| budget | reference | yes | — | — | BR-XCT-010 |

**Acceptance criteria**

- **AC-BUD-005-01 — Delete (BR-XCT-010)**
  Given "Food"
  When the user deletes it and confirms
  Then it no longer exists and no transaction changes
- **AC-BUD-005-02 — Declined (BR-XCT-010)**
  Given "Food"
  When the user declines the confirmation
  Then it still exists

**Edge cases**
- None.

**Assumptions**
- Deleting is a team proposal.

**Traceability:** FR-BUD-005 · BR-XCT-010 · SRC L262

### FR-BUD-006 — Tendency-to-exceed alert

**Description:** Warns when the spending pace projects an overrun.

**Actor:** system · **Trigger:** spending change; start of each day

**Preconditions**
- The alert is on; budgets notification type on.

**Main flow**
1. The system computes projected = spent ÷ elapsed days × total days (BR-BUD-006).
2. If projected > amount, elapsed ≥ 20% of the period and not yet fired this period (BR-BUD-008), it notifies.

**Alternative and error flows**
- None.

**Postconditions**
- The alert is marked fired for the period.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| tendencyAlert | boolean | yes | — | false | BR-BUD-006 |

**Acceptance criteria**

- **AC-BUD-006-01 — Projection fires (BR-BUD-006)**
  Given "Food" 1,000,000.00 for April (30 days) and 400,000.00 spent by the end of April 10
  When the projection is computed
  Then projected is 1,200,000.00 and the user is notified
- **AC-BUD-006-02 — Too early (BR-BUD-006)**
  Given 300,000.00 spent by the end of April 5 (5 of 30 days, 16.7%)
  When the projection is computed
  Then no notification is sent; if nothing changes, it is sent at the end of April 6 (20%) with projected 1,500,000.00
- **AC-BUD-006-03 — Once per period (BR-BUD-008)**
  Given the alert fired on April 10
  When more expenses keep the projection above the amount
  Then no further tendency notification is sent in April

**Edge cases**
- Elapsed days count whole days in the device time zone, the current day included.

**Traceability:** FR-BUD-006 · BR-BUD-006, BR-BUD-008 · DEC-038 · SRC L159

### FR-BUD-007 — Exceeded alert

**Description:** Warns when spending passes the amount.

**Actor:** system · **Trigger:** spending change

**Preconditions**
- The alert is on.

**Main flow**
1. When spent > amount (BR-BUD-007) and not yet fired this period (BR-BUD-008), the system notifies.

**Alternative and error flows**
- None.

**Postconditions**
- The alert is marked fired for the period.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| exceededAlert | boolean | yes | — | false | BR-BUD-007 |

**Acceptance criteria**

- **AC-BUD-007-01 — Equal is not exceeded (BR-BUD-007)**
  Given "Food" 800,000.00 with 790,000.00 spent
  When an expense of 10,000.00 is recorded
  Then spent is 800,000.00 and no notification is sent
- **AC-BUD-007-02 — Exceeded (BR-BUD-007)**
  Given spent 800,000.00
  When an expense of 0.01 is recorded
  Then the user is notified once
- **AC-BUD-007-03 — Fires again after dropping back (BR-BUD-008)**
  Given the alert fired, then an expense deleted bringing spent to 700,000.00
  When new expenses bring spent to 820,000.00
  Then one new notification is sent

**Edge cases**
- The alert turned on while spent is already above the amount sends nothing; it notifies after spent drops to the amount or below and exceeds it again (BR-BUD-008, BR-NOT-006). The tendency alert behaves the same way.

**Traceability:** FR-BUD-007 · BR-BUD-007, BR-BUD-008, BR-NOT-006 · DEC-075, DEC-086 · SRC L160

### FR-BUD-008 — Share a kept budget

**Actor:** user · **Trigger:** a budget period ended without being exceeded

**Acceptance criteria**

- **AC-BUD-008-01 — Achievement card (BR-XCT-011)**
  Given the budget "Food" ended November with 380,000.00 spent of 400,000.00
  When the user shares the achievement
  Then an image with "Budget kept", "Food", "November" and its icon is shared
- **AC-BUD-008-02 — Exceeded budget (BR-BUD-007)**
  Given the budget "Fun" ended November exceeded
  When the user opens it
  Then no achievement is offered
- **AC-BUD-008-03 — Created afterwards (DEC-290)**
  Given 380,000.00 spent on food in November and the budget "Food" of 400,000.00 created on December 5
  When the user opens the list of budgets
  Then no achievement is offered for November
- **AC-BUD-008-04 — Created without connection (DEC-290)**
  Given the budget "Food" of 400,000.00 created on November 30 without connection and uploaded on December 2
  When November ended with 380,000.00 spent on food
  Then the budget was created on November 30 for every device of the user and the achievement of November is offered

**Traceability:** FR-BUD-008 · DEC-211, DEC-290
