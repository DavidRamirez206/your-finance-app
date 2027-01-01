# DBT — Debts: specification

> Detailed specification of the debts domain.
> Requirements: `../01-elicitation/domains/dbt-debts.md`.

## 1. Overview

A debt tracks money lent to or borrowed from someone until it is repaid. Creating a debt and every
repayment or increase are transactions (they move account balances and follow the latest-transaction
rule) but are never income or expense: debts neither create nor destroy wealth. Borrowing from a bank
loan or credit card goes through those accounts and their installment plans.

Depends on: TRX, ACC, CUR, CPT, NOT. Feeds: STA (receivables, payables, debt-to-income), HOM gauges.

## 2. Entities

### Debt

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| kind | lent or borrowed | enum | yes | — | — | user |
| source | person | enum | yes | bank borrowing has no debt record (BR-DBT-011) | person | system |
| counterparty | Other party (person source) | reference | person source | from the registry (BR-DBT-007) | — | user |
| debtAccount | Loan or credit card account (bank sources) | reference | bank sources | loan or credit card | — | user |
| account | Account money left or entered at creation | reference | yes | — | — | user |
| currency | Currency of the debt | currency code | yes | — | account's currency (BR-DBT-003) | user |
| principal | Initial amount | money | yes | BR-TRX-001 | — | user |
| outstanding | Amount still owed | money | yes | principal + increases − repayments; ≥ 0 | principal | system |
| dueDate | Due date | date | yes | BR-DBT-005 | — | user |
| reminders | When it is reminded before its due date | list of enums | no | BR-DBT-023 | one day before | user |
| reminderTime | Time of its reminders | time | no | BR-DBT-023: any minute | the time of debts (BR-NOT-005) | user |
| dueDateHistory | Previous due dates with change dates | list | yes | append-only | empty | system |
| status | active or closed | enum | yes | section 3 | active | system |
| originTransaction | Transaction that created it | reference | yes | — | — | system |

### Debt record

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| debt | Debt | reference | yes | active debt | — | user |
| action | repay or increase | enum | yes | — | — | user |
| account | Account money leaves or enters | reference | yes | — | — | user |
| amount | Amount in the debt currency | money | yes | BR-TRX-001; repay ≤ outstanding (BR-DBT-004) | — | user |
| accountAmount | Amount in the account's currency | money | if currencies differ | as FR-CUR-005 | converted | system |
| transaction | The transaction recorded | reference | yes | origin = debt | — | system |

**Direction of money:** lent creation and lent increase take money out of the account; lent repayment
brings it in. Borrowed creation and increase bring money in; borrowed repayment takes it out.

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Active: debt created
    Active --> Closed: outstanding reaches 0
    Closed --> Active: the closing record is deleted
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| — | Active | creation confirmed | validations pass | origin transaction recorded |
| Active | Closed | repayment leaves outstanding 0 | — | moves to the closed list |
| Closed | Active | the record that closed it is deleted (FR-TRX-027) | it is still the latest of its account | back to the active list |
| Active | Active | due date passes | — | overdue notification once (FR-DBT-008) |

## 4. Domain invariants

- BR-DBT-001 — Every debt movement is a transaction.
- BR-DBT-002 — No debt movement is income or expense.
- 0 ≤ outstanding, and outstanding = principal + Σ increases − Σ repayments of non-deleted records.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| DebtDueSoon | the moment of a reminder of an active debt arrives | NOT (debts type) |
| DebtOverdue | an active debt passes its due date | NOT (debts type) |
| DebtClosed / DebtReopened | status changes | STA (receivables, payables) |

## 6. Permissions

Debts are private to their owner. Debts created by group splits (later release) are each owner's own.

## 7. Functional requirements

### FR-DBT-001 — Record money lent

**Description:** Money leaves an account and a receivable is tracked.

**Actor:** user · **Trigger:** "I lent"

**Preconditions**
- The user has an account with enough balance.

**Main flow**
1. The user picks or registers the counterparty (BR-DBT-007), the account, the amount (FR-XCT-001), the currency and the due date.
2. The system validates (BR-DBT-009, BR-DBT-005) and checks the account (BR-DBT-006).
3. When the debt is in another currency than the account's, the system computes what moves in the account and shows it with the rate (BR-DBT-003).
4. The system asks to confirm (BR-XCT-010); on confirmation it records the origin transaction (BR-DBT-001), which keeps the amount of the debt when the currencies differ (BR-TRX-027), and creates the active debt.

**Alternative and error flows**
- **A1 — Insufficient balance** (BR-DBT-006): rejected.
- **A2 — Missing data** (BR-DBT-009) or **past due date** (BR-DBT-005): rejected.
- **A3 — No stored rate between the two currencies** (BR-TRX-027): rejected.

**Postconditions**
- The debt is active with outstanding = principal; the account decreased.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| counterparty | reference | yes | registry | — | BR-DBT-007, BR-DBT-009 |
| account | reference | yes | user's account | — | BR-DBT-006 |
| amount | money | yes | 0.01–999,999,999.99 | — | BR-DBT-009 |
| currency | currency code | yes | user's currencies | account currency | BR-DBT-003 |
| dueDate | date | only when shared with a friend | ≥ today | none | BR-DBT-005 |
| monthlyRate | percentage | no | 0.01–100, up to 4 decimals | none | BR-DBT-018 |

**Acceptance criteria**

- **AC-DBT-001-01 — Lend (BR-DBT-001, BR-DBT-009)**
  Given "Wallet" 300,000.00 COP and counterparty "Luis Gómez"
  When the user lends 100,000.00 COP from "Wallet" to Luis, due 2026-04-30, and confirms
  Then "Wallet" has 200,000.00, an active debt with outstanding 100,000.00 exists, and the transaction is the latest of "Wallet"
- **AC-DBT-001-02 — Not an expense (BR-DBT-001)**
  Given the loan of AC-DBT-001-01 in March
  When March expenses are computed
  Then the 100,000.00 is not included
- **AC-DBT-001-03 — Insufficient balance (BR-DBT-006)**
  Given "Wallet" 50,000.00
  When the user tries to lend 60,000.00 from it
  Then it is rejected
- **AC-DBT-001-04 — Debt in another currency (BR-DBT-003)**
  Given "Wallet" in COP and a current rate of 1 USD = 4,000.00 COP
  When the user lends 50.00 USD from "Wallet"
  Then "Wallet" decreases by 200,000.00 COP and the debt is 50.00 USD
- **AC-DBT-001-05 — Due date in the past (BR-DBT-005)**
  Given today 2026-03-10
  When the due date is 2026-03-09
  Then it is rejected; 2026-03-10 is accepted
- **AC-DBT-001-06 — Counterparty from the registry (BR-DBT-007)**
  Given no counterparty "Marta Ruiz"
  When the user registers her while lending
  Then she appears in the counterparty registry
- **AC-DBT-001-07 — Confirmation (BR-XCT-010)**
  Given a loan filled in
  When the user declines the confirmation
  Then nothing changes
- **AC-DBT-001-08 — No category or payment method (BR-DBT-010)**
  Given the loan of AC-DBT-001-01
  When it is recorded
  Then its transaction has no category and no payment method
- **AC-DBT-001-09 — Its transaction keeps the amount of the debt (BR-DBT-003, BR-TRX-027)**
  Given the loan of AC-DBT-001-04
  When it is recorded
  Then its transaction is 200,000.00 COP in "Wallet" and keeps 50.00 USD
- **AC-DBT-001-10 — Without a due date (BR-DBT-005)**
  Given a debt filled in without a due date
  When the user confirms
  Then it is saved, is never overdue and gives no notice; one shared with a friend is rejected

**Edge cases**
- Lending from a credit card is a cash advance: not offered here; the user records a cash advance and then lends from the receiving account.

**Assumptions**
- Due date bounds and the use of the registry are team proposals.

**Traceability:** FR-DBT-001 · BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-006, BR-DBT-007, BR-DBT-009, BR-TRX-027, BR-XCT-010 · DEC-036, DEC-227 · SRC L190-191

### FR-DBT-002 — Record money borrowed from a person

**Description:** Money enters an account and a payable is tracked.

**Actor:** user · **Trigger:** "I borrowed" from a person

**Preconditions**
- None.

**Main flow**
1. The user picks or registers the counterparty, the receiving account, the amount, currency and due date.
2. The system validates (BR-DBT-009, BR-DBT-005), asks to confirm, records the origin transaction (BR-DBT-001, BR-DBT-003) and creates the debt.

**Alternative and error flows**
- **A1 — Missing data** (BR-DBT-009): rejected.

**Postconditions**
- The account increased; the debt is active.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| counterparty | reference | yes | registry | — | BR-DBT-007 |
| account, amount, currency, dueDate | as FR-DBT-001 | yes | as FR-DBT-001 | — | BR-DBT-003, BR-DBT-005, BR-DBT-009 |

**Acceptance criteria**

- **AC-DBT-002-01 — Borrow (BR-DBT-001)**
  Given "Checking" 0.00 and counterparty "Ana Pérez"
  When the user borrows 500,000.00 from Ana into "Checking", due 2026-06-30, and confirms
  Then "Checking" has 500,000.00 and an active borrowed debt of 500,000.00 exists
- **AC-DBT-002-02 — Not income (BR-DBT-001)**
  Given the debt of AC-DBT-002-01
  When the month's income is computed
  Then the 500,000.00 is not included
- **Withdrawn: AC-DBT-002-03** — Required due date (DEC-260: the due date is optional, AC-DBT-001-10)
- **AC-DBT-002-04 — Currency conversion (BR-DBT-003)**
  Given a COP account and a rate 1 USD = 4,000.00
  When the user borrows 100.00 USD into it
  Then the account increases by 400,000.00 COP and the debt is 100.00 USD
- **AC-DBT-002-05 — Counterparty required (BR-DBT-007)**
  Given a borrowing from a person
  When no counterparty is chosen
  Then it is rejected
- **AC-DBT-002-06 — Confirmation (BR-XCT-010)**
  Given a borrowing filled in
  When the user declines the confirmation
  Then nothing changes

**Edge cases**
- Borrowing into a credit card account reduces its debt; allowed.

**Traceability:** FR-DBT-002 · BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-007, BR-DBT-009, BR-XCT-010 · DEC-036 · SRC L190-192

### FR-DBT-003 — Borrow through a bank loan or a credit card

**Description:** Bank borrowing uses a loan or credit card account, created in the flow if needed, and generates its installment plan.

**Actor:** user · **Trigger:** "I borrowed" from bank loans or credit card

**Preconditions**
- None.

**Main flow**
1. The user picks the source (bank loan or credit card) and an existing account of that type, or creates one in the flow (FR-ACC-001 with the type preset) and returns.
2. The user enters the receiving account, the amount and, for a credit card, the number of installments.
3. The system checks the source account's bound (BR-ACC-004, BR-DBT-006), asks to confirm and records a transfer from the loan or card account to the receiving account (BR-DBT-001).
4. The system generates the plan: fixed installments with the loan's term (FR-ACC-015) or those of the card (FR-ACC-014).

**Alternative and error flows**
- **A1 — Above available credit** (BR-ACC-004): rejected.

**Postconditions**
- The loan or card balance decreased by the amount; the plan's installments are planned payments; the debt is followed through the account and its plan, with no debt record (BR-DBT-011).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| source | enum | yes | bank loan, credit card | — | — |
| debtAccount | reference | yes | loan or credit card account | — | BR-ACC-004 |
| account | reference | yes | ≠ debtAccount | — | BR-TRX-004 |
| amount | money | yes | 0.01–999,999,999.99 | — | BR-TRX-001 |

**Acceptance criteria**

- **AC-DBT-003-01 — New loan account in the flow (BR-DBT-001)**
  Given a user without loan accounts
  When they choose bank loan, create "Car loan" (MV 1%, term 12) in the flow, and borrow 10,000,000.00 into "Checking"
  Then "Car loan" has −10,000,000.00, "Checking" increased by 10,000,000.00, and 12 installments of 888,487.89 (last 888,487.85) are planned
- **AC-DBT-003-02 — Card above available credit (BR-ACC-004, BR-DBT-006)**
  Given "Visa" with credit limit 2,000,000.00 and balance −1,500,000.00
  When the user borrows 600,000.00 through it
  Then it is rejected
- **AC-DBT-003-03 — Not income (BR-DBT-001)**
  Given the loan of AC-DBT-003-01
  When the month's income is computed
  Then the 10,000,000.00 is not included
- **AC-DBT-003-04 — What is owed on the cards (BR-DBT-011, DEC-230)**
  Given "Visa" with balance −300,000.00 and "Master" with balance 0.00
  When the user looks at their debts
  Then they see that they owe 300,000.00 on "Visa", from which they reach its account, and nothing about "Master"; looking only at what others owe them, neither is shown
- **AC-DBT-003-05 — A card created in the flow goes on (FR-DBT-003, DEC-230)**
  Given a user without credit cards who chooses a cash advance
  When they create "Visa" there
  Then the cash advance from "Visa" opens; and leaving the creation without an account, an account that appears later opens nothing

**Edge cases**
- Cancelling the account creation returns to the debt flow without an account.

**Traceability:** FR-DBT-003 · BR-DBT-001, BR-DBT-006, BR-DBT-011, BR-ACC-004 · DEC-037, DEC-046, DEC-230 · SRC L192

### FR-DBT-004 — Add a debt record

**Description:** Repay or increase an active debt.

**Actor:** user · **Trigger:** adding a record to a debt

**Preconditions**
- The debt is active.

**Main flow**
1. The user picks repay or increase, the account and the amount in the debt currency.
2. The system validates (BR-DBT-004 for repayments), computes and shows what moves in an account of another currency (BR-DBT-003) and checks the account when money leaves it (BR-DBT-006).
3. The system asks to confirm and records the transaction (BR-DBT-001); outstanding is updated; at 0 the debt closes (FR-DBT-009).

**Alternative and error flows**
- **A1 — Repayment above outstanding** (BR-DBT-004): rejected, showing the outstanding amount.
- **A2 — Insufficient balance** (BR-DBT-006): rejected.

**Postconditions**
- The record is the latest transaction of its account.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| action | enum | yes | repay, increase | — | — |
| account | reference | yes | — | debt's account | BR-DBT-006 |
| amount | money | yes | 0.01–999,999,999.99; repay ≤ outstanding | — | BR-DBT-004 |

**Acceptance criteria**

- **AC-DBT-004-01 — Partial repayment of a lent debt (BR-DBT-001)**
  Given a lent debt of 100,000.00 to Luis and "Wallet" 200,000.00
  When Luis repays 40,000.00 into "Wallet" and the user confirms
  Then outstanding is 60,000.00 and "Wallet" has 240,000.00
- **AC-DBT-004-02 — Repayment above outstanding (BR-DBT-004)**
  Given outstanding 60,000.00
  When the user records a repayment of 60,000.01
  Then it is rejected and 60,000.00 is shown
- **AC-DBT-004-03 — Repaying a borrowed debt needs funds (BR-DBT-006)**
  Given a borrowed debt of 500,000.00 and "Checking" 100,000.00
  When the user repays 150,000.00 from "Checking"
  Then it is rejected
- **AC-DBT-004-04 — Increase a borrowed debt (BR-DBT-001)**
  Given a borrowed debt of 500,000.00 into "Checking"
  When the user increases it by 200,000.00 into "Checking"
  Then outstanding is 700,000.00 and "Checking" increased by 200,000.00
- **AC-DBT-004-05 — Record in debt currency (BR-DBT-003)**
  Given a lent debt of 50.00 USD and a COP account, rate 1 USD = 4,100.00
  When 20.00 USD is repaid into the COP account
  Then outstanding is 30.00 USD and the account increases by 82,000.00 COP
- **AC-DBT-004-06 — Confirmation (BR-XCT-010)**
  Given a record filled in
  When the user declines the confirmation
  Then nothing changes
- **AC-DBT-004-07 — Old record: note and tags only (BR-DBT-010, BR-TRX-011)**
  Given a repayment that is no longer the latest of its account
  When the user changes its note and tags and confirms
  Then they are saved; giving it a category is rejected
- **AC-DBT-004-08 — A credit card in a debt (BR-DBT-009)**
  Given a lent debt, a borrowed one and a credit card
  When the user increases the lent debt from the card, or records in the card what comes back or what is borrowed
  Then it is refused and the card does not change; the card can pay back the borrowed one

**Edge cases**
- Records on a closed debt are not possible; deleting the closing record reopens it first.

**Assumptions**
- The repayment limit (BR-DBT-004) is a team proposal.

**Traceability:** FR-DBT-004 · BR-DBT-001, BR-DBT-003, BR-DBT-004, BR-DBT-006, BR-XCT-010 · SRC L188

### FR-DBT-005 — Active debts

**Description:** The 10 most recent active debts, searchable, plus the full filterable list.

**Actor:** user · **Trigger:** opening debts

**Preconditions**
- None.

**Main flow**
1. The system shows the 10 most recently created active debts with counterparty or account, kind, outstanding, currency and due date (BR-DBT-008).
2. The user searches (BR-XCT-012) or opens the full list, filterable by kind, counterparty, currency and due-date range.

**Alternative and error flows**
- **A1 — None**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 | empty | BR-XCT-012 |
| filters | kind, counterparty, currency, due-date range | no | — | none | — |

**Acceptance criteria**

- **AC-DBT-005-01 — Ten most recent (BR-DBT-008)**
  Given 12 active debts created on 12 different days
  When the user opens active debts
  Then the 10 newest are shown and the other 2 are in the full list
- **AC-DBT-005-02 — Search (BR-XCT-012)**
  Given active debts with "Ana Pérez" and "Luis Gómez"
  When the user searches "luis"
  Then only Luis's debt is listed
- **AC-DBT-005-03 — Filter by kind**
  Given lent and borrowed active debts
  When the full list is filtered to borrowed
  Then only borrowed debts are listed

**Edge cases**
- Overdue debts are marked as overdue.

**Assumptions**
- The filters are a team proposal.

**Traceability:** FR-DBT-005 · BR-DBT-008, BR-XCT-012 · SRC L186-188

### FR-DBT-006 — Closed debts

**Description:** History of closed debts with the same filters.

**Actor:** user · **Trigger:** opening closed debts

**Preconditions**
- None.

**Main flow**
1. The system lists closed debts, most recently closed first, with their records.

**Alternative and error flows**
- **A1 — None**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| filters | as FR-DBT-005 | no | — | none | — |

**Acceptance criteria**

- **AC-DBT-006-01 — Closed listed**
  Given a debt fully repaid on 2026-03-01
  When the user opens closed debts
  Then it is listed with its repayment records
- **AC-DBT-006-02 — Not in active**
  Given that closed debt
  When the user opens active debts
  Then it is not listed

**Edge cases**
- A reopened debt leaves the closed list.

**Traceability:** FR-DBT-006 · SRC L189

### FR-DBT-007 — Extend the due date

**Description:** An active debt's due date can be moved later, any number of times, keeping history.

**Actor:** user · **Trigger:** extending

**Preconditions**
- The debt is active.

**Main flow**
1. The user enters a new due date later than the current one (BR-DBT-005) and confirms.
2. The system appends the previous date to the history and stores the new one; an overdue mark is cleared if the new date is in the future.

**Alternative and error flows**
- **A1 — Not later** (BR-DBT-005): rejected.

**Postconditions**
- The overdue notification can fire again for the new date.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| dueDate | date | yes | > current due date | — | BR-DBT-005 |

**Acceptance criteria**

- **AC-DBT-007-01 — Extend twice (BR-DBT-005)**
  Given a debt due 2026-04-30
  When the user extends it to 2026-05-31 and later to 2026-06-30
  Then the due date is 2026-06-30 and the history lists 2026-04-30 and 2026-05-31
- **AC-DBT-007-02 — Same date rejected (BR-DBT-005)**
  Given a debt due 2026-04-30
  When the user enters 2026-04-30
  Then it is rejected
- **AC-DBT-007-03 — First due date (BR-DBT-005)**
  Given a debt without a due date
  When the user sets 2026-05-31
  Then that is its due date and its history lists no earlier one

**Edge cases**
- Extending is not a transaction and does not touch the latest-transaction rule.

**Traceability:** FR-DBT-007 · BR-DBT-005 · DEC-036 · SRC L191

### FR-DBT-008 — Overdue debt notification

**Description:** One notification when an active debt passes its due date.

**Actor:** system · **Trigger:** the time chosen for debts (09:00 by default, BR-NOT-005) on the day after the due date, in the user's time zone

**Preconditions**
- Debts notification type on.

**Main flow**
1. On the day after the due date, once the time chosen for debts is reached, if the debt is still active, the system notifies once.

**Alternative and error flows**
- None.

**Postconditions**
- The debt is marked overdue.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-DBT-008-01 — Overdue once**
  Given an active debt due 2026-04-30
  When 2026-05-01 starts and later 2026-05-02 starts
  Then one notification is sent on 2026-05-01 and none on 2026-05-02
- **AC-DBT-008-02 — Closed in time**
  Given a debt due 2026-04-30 fully repaid on 2026-04-29
  When 2026-05-01 starts
  Then no notification is sent

**Edge cases**
- Extended after notifying: a new notification can follow the new date.

**Traceability:** FR-DBT-008 · DEC-036

### FR-DBT-009 — Close a debt

**Description:** A debt closes at outstanding 0 and reopens if the closing record is deleted.

**Actor:** system · **Trigger:** a record leaves outstanding 0; deletion of that record

**Preconditions**
- None.

**Main flow**
1. When outstanding becomes 0, the system sets the debt to closed.
2. When the closing record is deleted (possible only while it is the latest, BR-TRX-010), the debt returns to active.

**Alternative and error flows**
- None.

**Postconditions**
- Receivables and payables update.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-DBT-009-01 — Close at zero**
  Given outstanding 60,000.00
  When a repayment of 60,000.00 is confirmed
  Then the debt is closed
- **AC-DBT-009-02 — Reopen on deletion**
  Given that closing repayment is the latest transaction of its account
  When the user deletes it
  Then the debt is active with outstanding 60,000.00

**Edge cases**
- Deleting the origin transaction of a debt with no records deletes the debt.

**Assumptions**
- Automatic closing and reopening are team proposals.

**Traceability:** FR-DBT-009 · SRC L187-189

### FR-DBT-010 — Lend to a friend with a linked debt

**Actor:** lender · **Trigger:** recording a lent debt

**Preconditions**
- Connectivity; the counterparty is a friend.

**Main flow**
1. The user records a lent debt (FR-DBT-001) choosing a friend; the movement goes out of their account.
2. The friend receives it to accept or decline (FR-DBT-011).

**Acceptance criteria**

- **AC-DBT-010-01 — Offered to the friend (BR-DBT-012)**
  Given Ana and Luis are friends
  When Ana lends Luis 200,000.00 from "Wallet" as a linked debt
  Then Ana has a lent debt of 200,000.00, "Wallet" lost 200,000.00 and Luis has it to accept
- **AC-DBT-010-02 — Only friends (BR-SHR-003)**
  Given Ana and Marta are not friends
  When Ana records a linked debt
  Then Marta is not offered

**Traceability:** FR-DBT-010 · BR-DBT-012, BR-SHR-003 · DEC-113

### FR-DBT-011 — Accept or decline a linked debt

**Actor:** borrower · **Trigger:** linked debt received

**Main flow**
1. Accepting asks for the account where the money arrived and records it there as a borrowed debt.
2. Declining deletes the debt for both (BR-DBT-013).

**Acceptance criteria**

- **AC-DBT-011-01 — Accept (BR-DBT-013)**
  Given Ana's linked debt of 200,000.00 to Luis
  When Luis accepts it into "Bank"
  Then Luis has a borrowed debt of 200,000.00, "Bank" gained 200,000.00, and both see the same pending balance
- **AC-DBT-011-02 — Decline (BR-DBT-013)**
  Given Ana's linked debt of 200,000.00, still the latest transaction of "Wallet"
  When Luis declines
  Then the debt and Ana's movement are deleted and "Wallet" gets the 200,000.00 back
- **AC-DBT-011-03 — Declined when no longer the latest (BR-DBT-013)**
  Given Ana's linked debt of 200,000.00 from "Wallet", followed by an expense of hers in "Wallet"
  When Luis declines
  Then Ana keeps a lent debt of 200,000.00 with counterparty "Luis" unlinked, "Wallet" does not change, and Ana is told
- **AC-DBT-011-04 — Another currency (BR-DBT-012)**
  Given Ana's linked debt of 100.00 USD to Luis, who has only COP
  When Luis accepts it into "Bank" (COP) at the rate of the day, 4,100.00
  Then USD is among his currencies, his debt is 100.00 USD and "Bank" gained 410,000.00 COP

**Traceability:** FR-DBT-011 · BR-DBT-012, BR-DBT-013 · DEC-113, DEC-124

### FR-DBT-012 — Repay a linked debt

**Actor:** borrower, lender · **Trigger:** recording a repayment

**Preconditions**
- Connectivity.

**Main flow**
1. The borrower records a repayment from one of their accounts, or the lender one into theirs; it counts for both at once.
2. The other person confirms it choosing the account where it arrived, or the one it left, or rejects it.

**Acceptance criteria**

- **AC-DBT-012-01 — Counts at once (BR-DBT-014)**
  Given the accepted linked debt of 200,000.00
  When Luis repays 50,000.00 from "Bank"
  Then both see 150,000.00 pending and Ana has it to confirm
- **AC-DBT-012-02 — Confirm (BR-DBT-014)**
  Given Luis's repayment of 50,000.00
  When Ana confirms it into "Wallet"
  Then "Wallet" gained 50,000.00
- **AC-DBT-012-03 — Reject (BR-DBT-014)**
  Given Luis's repayment of 50,000.00
  When Ana rejects it
  Then it is reverted for both: 200,000.00 pending and "Bank" gets the 50,000.00 back
- **AC-DBT-012-04 — Offline (BR-DBT-014)**
  Given Luis without a connection
  When he tries to repay
  Then nothing is recorded and he is told a connection is needed
- **AC-DBT-012-05 — Rejected when no longer the latest (BR-DBT-014)**
  Given Luis's repayment of 50,000.00 from "Bank", followed by an expense of his in "Bank"
  When Ana rejects the repayment
  Then 200,000.00 is pending for both, the 50,000.00 stays in "Bank" as Luis's expense marked "Rejected repayment" without a category, and Luis is told
- **AC-DBT-012-07 — Recorded by the lender (BR-DBT-014)**
  Given the accepted linked debt of 200,000.00
  When Ana records that Luis paid her 50,000.00 into "Wallet", and Luis confirms it from "Bank"
  Then "Wallet" gained and both see 150,000.00 pending from the first moment, "Bank" loses 50,000.00 when he confirms, and Ana cannot answer it herself
- **AC-DBT-012-08 — Rejected by the borrower (BR-DBT-014)**
  Given a repayment of 50,000.00 recorded by Ana
  When Luis rejects it
  Then 200,000.00 is pending for both, and Ana's movement is deleted, or stays as her income marked "Rejected repayment" when it is no longer the latest

**Traceability:** FR-DBT-012 · BR-DBT-014 · DEC-113, DEC-252

### FR-DBT-013 — Change a linked debt

**Actor:** lender or borrower · **Trigger:** changing amount, currency or due date

**Main flow**
1. The change is proposed; it applies to both only when the other accepts it.

**Acceptance criteria**

- **AC-DBT-013-01 — Needs the other (BR-DBT-013)**
  Given the accepted linked debt due 30 April
  When Ana proposes 31 May and Luis accepts
  Then both see 31 May; had he declined, both would still see 30 April
- **AC-DBT-013-02 — Notes are personal (BR-DBT-012)**
  Given the linked debt
  When Luis changes his note
  Then Ana's note does not change and nothing needs acceptance
- **AC-DBT-013-03 — Adjusting the amount (BR-DBT-013)**
  Given the accepted linked debt of 200,000.00 with 50,000.00 repaid
  When Ana proposes an adjustment of −30,000.00 and Luis accepts
  Then both see the adjustment in the history and 120,000.00 pending, and no account changes; an adjustment of −200,000.00 is refused
- **AC-DBT-013-04 — The currency does not change (BR-DBT-013)**
  Given the accepted linked debt in COP
  When Ana looks for changing its currency
  Then it is not offered
- **AC-DBT-013-05 — Movements are not deleted (BR-DBT-013)**
  Given the accepted linked debt with Luis's repayment of 50,000.00 as the latest movement of his account
  When Ana deletes her creation of the debt or Luis deletes his repayment
  Then both are refused and both still see 150,000.00 pending

**Traceability:** FR-DBT-013 · BR-DBT-012, BR-DBT-013 · DEC-113, DEC-149

### FR-DBT-016 — Settle what two people owe each other

**Actor:** user · **Trigger:** debts on both sides with a person, in one currency

**Main flow**
1. The system shows what the person owes, what the user owes and the net (BR-DBT-017).
2. The user chooses to settle it all or to cancel only what is owed both ways, and an account in that currency.
3. The system asks to confirm and records the repayments.

**Acceptance criteria**

- **AC-DBT-016-01 — The net (BR-DBT-017)**
  Given Luis owes Ana 20,000.00 and Ana owes Luis 15,000.00 in COP and 10.00 in USD
  When Ana looks at her debts
  Then she sees that Luis owes her a net of 5,000.00 COP; the debt in USD, alone on its side, has no net
- **AC-DBT-016-02 — Settled with one payment (BR-DBT-017)**
  Given the same debts and "Wallet" with 0.00
  When Ana settles it all in "Wallet"
  Then both debts in COP are closed and "Wallet" has 5,000.00
- **AC-DBT-016-03 — Only what is owed both ways (BR-DBT-017)**
  Given the same debts
  When Ana cancels only what is owed both ways
  Then her debt is closed, Luis owes her 5,000.00 and "Wallet" does not change
- **AC-DBT-016-04 — All or nothing (BR-DBT-017)**
  Given Ana owes Luis 20,000.00, he owes her 15,000.00 and "Wallet" has 4,999.99
  When Ana settles it all in "Wallet"
  Then it is refused and no repayment is recorded

**Traceability:** FR-DBT-016 · BR-DBT-017, BR-DBT-014 · DEC-255

### FR-DBT-017 — Monthly interest of a debt

**Description:** The user knows what a debt costs each month, before recording it and after.

**Actor:** user · **Trigger:** saying that a debt has interest

**Main flow**
1. The user gives the monthly percentage.
2. The system calculates the interest of a month and, on request, the next 6 months: date, interest and total until then (BR-DBT-018).
3. When the interest is paid, the user records it: the system proposes the transaction with its amount and account, and the user chooses the category (FR-TRX-001, FR-TRX-002).

**Postconditions**
- The debt keeps its percentage; what is owed does not change with the interest.

**Acceptance criteria**

- **AC-DBT-017-01 — Month and outlook (BR-DBT-018)**
  Given 1,000,000.00 owed at 5 % a month since 2026-01-31
  When the user asks for the next 6 months on 2026-03-10
  Then each costs 50,000.00, from 2026-03-31 to 2026-08-31, 2026-04-30 among them, and in total they cost 300,000.00

**Traceability:** FR-DBT-017 · BR-DBT-018 · DEC-260

### FR-DBT-018 — Forgive a debt

**Description:** A debt that will not be repaid closes without inventing a payment.

**Actor:** user · **Trigger:** forgiving an active debt

**Main flow**
1. The user confirms (BR-XCT-010).
2. The system closes the debt and keeps what was forgiven (BR-DBT-019).

**Alternative and error flows**
- **A1 — Not this way** (BR-DBT-019): a bank loan, a debt shared with a friend or a part of a shared expense is rejected.

**Postconditions**
- No account changes.

**Acceptance criteria**

- **AC-DBT-018-01 — Forgive (BR-DBT-019)**
  Given a debt of 100,000.00 with 60,000.00 still owed
  When the user forgives it
  Then it is closed, 60,000.00 are kept as forgiven and no balance changes
- **AC-DBT-018-02 — Undo (BR-DBT-019)**
  Given that debt
  When the user undoes it
  Then it is active again with 60,000.00 owed

**Traceability:** FR-DBT-018 · BR-DBT-019, BR-XCT-010 · DEC-260

### FR-DBT-019 — Debts that already existed

**Description:** Debts from before the user had the system are recorded without inventing an income or an expense.

**Actor:** user · **Trigger:** recording a debt that was owed before

**Main flow**
1. The user says that the debt already existed and gives what is still owed, the person, company or bank, and the account its payments use.
2. The system records the debt and leaves the balance of the account as it was (BR-DBT-020).

**Alternative and error flows**
- **A1 — Shared with a friend** (BR-DBT-020): rejected.
- **A2 — Delete** (BR-DBT-001): with records it is rejected; without them the debt and its installments go.

**Postconditions**
- No balance, transaction or statistic changes; later repayments follow FR-DBT-004.

**Acceptance criteria**

- **AC-DBT-019-01 — Lent before (BR-DBT-020)**
  Given "Wallet" with 40,000.00 whose latest transaction is an expense, and 100,000.00 lent to Luis before and due on 2026-02-28
  When the user records it on 2026-03-10 as a debt that already existed
  Then Luis owes 100,000.00, "Wallet" keeps 40,000.00 and that expense goes on being its latest transaction; a repayment of 30,000.00 leaves it with 70,000.00
- **AC-DBT-019-02 — Bank loan (BR-DBT-020)**
  Given a bank loan with 1,200,000.00 and 12 months left
  When the user records it as one that already existed
  Then its account does not change and 12 installments are planned from one month later; deleting the loan deletes them

**Traceability:** FR-DBT-019 · BR-DBT-020, BR-DBT-001, BR-DBT-005 · DEC-270

### FR-DBT-020 — Monthly insurance of a bank loan

**Description:** The installment the user pays is the one the bank charges, insurance included, and only its principal lowers the loan.

**Actor:** user · **Trigger:** recording a bank loan with insurance

**Main flow**
1. The user gives the monthly amount of the insurance.
2. The system adds it to every installment (BR-DBT-021).
3. When an installment is paid, the system records the repayment, the interest and the insurance.

**Alternative and error flows**
- **A1 — Not a bank loan, or an amount out of range** (BR-DBT-021): rejected.

**Postconditions**
- What is owed is lowered by the principal only.

**Acceptance criteria**

- **AC-DBT-020-01 — Paid with the installment, undone with it (BR-DBT-021, BR-PLN-013)**
  Given a loan of 1,200,000.00 at 2 % a month in 12 months, with an insurance of 15,000.00 a month
  When its first installment is paid
  Then the account lowers by principal, interest and 15,000.00, this one an expense in "Insurance", and the loan by the principal only; deleting the latest of the three undoes them all and leaves the installment pending
- **AC-DBT-020-02 — Paid ahead (BR-DBT-021, BR-ACC-029)**
  Given that loan
  When the user pays 600,000.00 ahead to have lower installments
  Then the 12 installments left have 15,000.00 of insurance each

**Traceability:** FR-DBT-020 · BR-DBT-021, BR-DBT-015, BR-PLN-013, BR-ACC-029 · DEC-272

### FR-DBT-021 — Totals of the debts

**Description:** Everything the user owes and everything they are owed, at a glance.

**Actor:** user · **Trigger:** looking at the active debts

**Main flow**
1. The system adds up what is outstanding of the active borrowed debts, and what the user owes on their credit card, loan and mortgage accounts (BR-DBT-022).
2. The system adds up what is outstanding of the active lent debts.
3. The system shows both totals in the local currency and, when some of what is owed is on those accounts, how much.

**Alternative and error flows**
- **A1 — A currency without a stored rate** (BR-CUR-008): it is left out of its total and named.
- **A2 — Nothing owed on either side**: there are no totals.

**Postconditions**
- Nothing is saved.

**Acceptance criteria**

- **AC-DBT-021-01 — Both totals (BR-DBT-022)**
  Given COP as the local currency, two active lent debts with 300,000.00 and 50,000.00 outstanding, an active borrowed one with 120,000.00 and a closed one
  When the user looks at the active debts
  Then they owe 120,000.00 and are owed 350,000.00
- **AC-DBT-021-02 — Cards, loans and mortgages (BR-DBT-022)**
  Given those debts, a credit card with a balance of −80,000.00 and a savings account with 500,000.00
  When the user looks at the active debts
  Then they owe 200,000.00, and the system says that 80,000.00 of them are on cards, loans and mortgages
- **AC-DBT-021-03 — Other currencies (BR-CUR-006, BR-CUR-008)**
  Given an active lent debt of 50,000.00 COP, another of 10.00 USD at 4,000 COP per dollar, and one of 5.00 EUR without a stored rate
  When the user looks at the active debts
  Then they are owed 90,000.00 COP, and the system says that EUR is left out
- **AC-DBT-021-04 — Searching and filtering (BR-DBT-022)**
  Given the debts of AC-DBT-021-01
  When the user looks only at the lent ones
  Then both totals stay the same

**Edge cases**
- Nothing owed on either side → no totals, and the message for a user without debts.

**Traceability:** FR-DBT-021 · BR-DBT-022, BR-CUR-006, BR-CUR-008 · DEC-325

### FR-DBT-022 — Reminders before the due date

**Description:** An active debt, or each installment of a bank loan, is reminded before it is due, as the user chose for it.

**Actor:** system, for the reminder; user, to choose it · **Trigger:** the moment of a reminder reached; recording a debt, or changing the reminders of one

**Preconditions**
- The debt is active and has a due date (BR-DBT-023).
- To be told: the debts notification type is on (BR-NOT-002).

**Main flow**
1. The user records a debt with a due date and, if they want, chooses its reminders and their time. Before saving they are told when the next one comes.
2. On the day of each reminder, at the time of the debt or at the time of debts, in the user's time zone, if the debt is still active the system notifies: who owes whom, when it is due and what is still owed.
3. At any moment while the debt is active, the user changes its reminders or their time after confirming.

**Alternative and error flows**
- **A1 — Nothing chosen** (BR-DBT-023): it is reminded one day before, at the time of debts.
- **A2 — Options that are not allowed** (BR-DBT-023): refused, nothing changes, and the user is told why.
- **A3 — The due date moves** (FR-DBT-007, FR-DBT-013): the same reminders hold for the new date.
- **A4 — The debt is closed, forgiven or deleted before**: nothing more is sent, and what was told about it leaves the notifications of the phone.
- **A5 — A bank loan** (BR-DBT-023): in step 2 the system tells of each pending installment: of which bank it is, when it is due and how much it is. One that is still pending the day after is asked about once more, and the notification leads to the installment, where it is paid (FR-PLN-005).

**Postconditions**
- One notification per debt and reminder day, whoever raises it (BR-NOT-010).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| reminders | enums | no | none, or 1 to 3 different ones | one day before | BR-DBT-023 |
| reminderTime | time | no | any minute, 00:00–23:59 | the time of debts | BR-DBT-023, BR-NOT-005 |

**Acceptance criteria**

- **AC-DBT-022-01 — One day before, without choosing (BR-DBT-023)**
  Given an active debt with Ana due 2026-04-30 with 50,000.00 COP outstanding, whose reminders nobody chose, and the time of debts at 09:00
  When 2026-04-29 09:00 arrives
  Then the user is told once that it is due tomorrow, with the 50,000.00
- **AC-DBT-022-02 — The chosen ones, at their time (BR-DBT-023)**
  Given that debt reminded one week before and on the due date at 18:45
  When the days from 2026-04-23 to 2026-04-30 go by
  Then the user is told on 2026-04-23 and on 2026-04-30, at 18:45, and nothing is sent at 09:00 nor on any other day
- **AC-DBT-022-03 — Paid before (BR-DBT-023)**
  Given that debt repaid in full on 2026-04-28
  When 2026-04-29 09:00 arrives
  Then nothing is sent
- **AC-DBT-022-04 — None (BR-DBT-023)**
  Given that debt without reminders
  When 2026-04-29, 2026-04-30 and 2026-05-01 go by
  Then the only notification is the one of the day after the due date (FR-DBT-008)
- **AC-DBT-022-05 — What cannot be chosen (BR-DBT-023)**
  Given that debt
  When the user sets its four reminders, the same one twice or a time with seconds, or sets reminders for a debt without a due date or a closed one
  Then it is refused and the reminders stay as they were
- **AC-DBT-022-06 — A moment that had passed (BR-DBT-023)**
  Given it is 10:00 on 2026-04-29
  When the user records a debt due 2026-04-30, and later that day moves its due date to 2026-05-15
  Then nothing is sent on 2026-04-29 nor on 2026-04-30, and the user is told on 2026-05-14 at 09:00
- **AC-DBT-022-07 — Each one theirs (BR-DBT-023)**
  Given a debt that Luis lent to Ana, shared with her and due 2026-04-30
  When Luis chooses three days before and Ana chooses none
  Then on 2026-04-27 only Luis is told, and Ana's choice is not shown to him
- **AC-DBT-022-08 — The next reminder is told before saving (BR-DBT-023)**
  Given it is 10:00 on 2026-04-29
  When the user fills in a debt due 2026-04-30 reminded one day before at 09:00, and then adds the one on the due date
  Then they are told that no reminder is left to come, and then that the next one comes tomorrow at 09:00
- **AC-DBT-022-09 — A bank loan (BR-DBT-023)**
  Given a loan from Banco Uno with installments of 113,471.52 COP due on the 10th of each month from 2026-04 to 2027-03, whose reminders nobody chose, and the time of debts at 09:00
  When 2026-04-09 and 2026-04-11 arrive at 09:00 with the first one pending
  Then the user is told that it is due tomorrow, with its amount, and then asked whether they paid it; once they confirm it nothing more is told of it, the next one is told on 2026-05-09, and of the last one the day after only tells that the loan is overdue
- **AC-DBT-022-10 — Without a connection (BR-NOT-010, BR-NOT-014)**
  Given the debt of AC-DBT-022-02 on a phone without a connection
  When 2026-04-23 18:45 and 2026-04-30 18:45 arrive
  Then the phone tells each one by itself, the second takes the place of the first, and the one of the server is not shown again when the connection is back

**Edge cases**
- A debt recorded after the moment of all its reminders: only the notice of the day after the due date comes.
- A debt that got its due date later: one day before, until the user chooses.
- A time that the clocks of the user's zone skip on the day they change comes as much later as they skip.

**Traceability:** FR-DBT-022 · BR-DBT-023, BR-NOT-002, BR-NOT-005, BR-NOT-010, BR-NOT-014 · DEC-331, DEC-206, DEC-311
