# DBT — Debts

> Requirements catalog for the debts domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Money lent to or borrowed from people, banks and credit cards: creation, debt records, due dates, the
active and closed lists, and how debts stay neutral to wealth. Debt records are transactions (TRX);
loan and credit card interest is in ACC.

## Functional requirements

### FR-DBT-001 — Record money lent

- **Statement:** The user can record money lent to a counterparty, with the account the money leaves, the amount, the currency and a due date, after confirming.
- **Source:** SRC L190-191
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-006, BR-DBT-007, BR-DBT-009, BR-XCT-010
- **Screen notes:** UI-DBT-001
- **Depends on:** FR-XCT-001

### FR-DBT-002 — Record money borrowed from a person

- **Statement:** The user can record money borrowed from a counterparty, with the account the money enters, the amount, the currency and a due date, after confirming.
- **Source:** SRC L190-192
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-007, BR-DBT-009, BR-XCT-010
- **Screen notes:** UI-DBT-001

### FR-DBT-003 — Borrow through a bank loan or a credit card

- **Statement:** When borrowing from a bank loan or a credit card, the user chooses an existing loan or credit card account, or creates that account within the same flow and then continues. The loan or card balance decreases and the money enters the chosen account; the system generates the installment plan. No debt record is created (BR-DBT-011).
- **Source:** SRC L192; DEC-037, DEC-046, DEC-090
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-006, BR-DBT-011, BR-ACC-004
- **Depends on:** FR-ACC-001, FR-ACC-014, FR-ACC-015
- **Notes:** A loan disbursement is recorded as a transfer from the loan account; a credit card cash advance follows FR-TRX-029.

### FR-DBT-004 — Add a debt record

- **Statement:** The user can add a record to an active debt to repay it or to increase it, with the account money leaves or enters and the amount in the debt's currency, after confirming.
- **Source:** SRC L188
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-004, BR-DBT-006, BR-XCT-010

### FR-DBT-005 — Active debts

- **Statement:** The user can see the active debts, most recent first, search them, and open the full list of debts with filters.
- **Source:** SRC L186-188
- **Status:** assumed
- **Assumption:** The source does not list the filters; proposed: kind (lent or borrowed), counterparty, currency and due-date range.
- **Rules:** BR-DBT-008, BR-XCT-012
- **Screen notes:** UI-DBT-001

### FR-DBT-006 — Closed debts

- **Statement:** The user can see the history of closed debts, with the same filters as FR-DBT-005.
- **Source:** SRC L189
- **Status:** confirmed
- **Screen notes:** UI-DBT-001

### FR-DBT-007 — Extend the due date

- **Statement:** The user can extend the due date of an active debt any number of times; every change is kept in the debt's history.
- **Source:** SRC L191; DEC-036
- **Status:** confirmed
- **Rules:** BR-DBT-005

### FR-DBT-008 — Overdue debt notification

- **Statement:** The system shall notify the user when an active debt passes its due date, at the time chosen for debts (09:00 by default) on the day after the due date.
- **Source:** DEC-036, DEC-091
- **Status:** confirmed
- **Depends on:** FR-NOT-003

### FR-DBT-009 — Close a debt

- **Statement:** The system shall close a debt when its outstanding amount reaches 0, and reopen it if the record that closed it is deleted.
- **Source:** SRC L187-189
- **Status:** assumed
- **Assumption:** The source names active and closed debts without saying how one becomes the other.

## Business rules

### BR-DBT-001 — Debts are transactions

- **Rule:** Creating a debt and every debt record are transactions and follow the latest-transaction rule and soft delete (BR-TRX-009 to BR-TRX-013).
- **On violation:** See those rules.
- **Source:** SRC L186
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-003, FR-DBT-004

### BR-DBT-002 — Debts are neutral to wealth

- **Rule:** Creating a debt and repaying or increasing it are never counted as income or expense in statistics, budgets or reports. They change account balances and the receivables and payables figures only. Interest on loans and credit cards is an expense (BR-ACC-016).
- **On violation:** —
- **Source:** SRC L193
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-004

### BR-DBT-003 — Debt currency

- **Rule:** A debt has a currency, by default the currency of the account chosen at creation. Every record is expressed in that currency; if the account's currency differs, the amount is converted as in cross-currency transfers (FR-CUR-005).
- **On violation:** —
- **Source:** SRC L188; DEC-036
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-004

### BR-DBT-004 — Repayment limit

- **Rule:** A repayment cannot exceed the outstanding amount of the debt.
- **On violation:** The record is rejected, showing the outstanding amount.
- **Source:** SRC L188
- **Status:** assumed
- **Assumption:** Overpaying a debt is not described; refusing it keeps the debt consistent.
- **Applies to:** FR-DBT-004

### BR-DBT-005 — Due dates

- **Rule:** The due date is required and cannot be earlier than the creation date. An extension must set a date later than the current due date.
- **On violation:** The date is rejected.
- **Source:** SRC L191; DEC-036
- **Status:** assumed
- **Assumption:** Date bounds are team proposals.
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-007

### BR-DBT-006 — Balance checks

- **Rule:** Money leaving an account for a debt (lending, repaying a borrowed debt, increasing a lent debt) is subject to BR-ACC-004 and BR-ACC-005.
- **On violation:** The operation is rejected.
- **Source:** SRC L130
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-003, FR-DBT-004

### BR-DBT-007 — Counterparty of a debt

- **Rule:** A debt with a person names a counterparty from the registry (FR-CPT-001), which can be created within the flow.
- **On violation:** —
- **Source:** SRC L191
- **Status:** assumed
- **Assumption:** The source asks for "the name"; using the counterparty registry avoids duplicate people.
- **Applies to:** FR-DBT-001, FR-DBT-002

### BR-DBT-008 — Active list size

- **Rule:** The active debts list shows the 10 most recent active debts; the rest are reached through the full list.
- **On violation:** —
- **Source:** SRC L187
- **Status:** confirmed
- **Applies to:** FR-DBT-005

### BR-DBT-009 — Required data of a debt

- **Rule:** Counterparty (or loan/credit card account), account, amount (BR-TRX-001), currency and due date are required.
- **On violation:** The debt is not saved.
- **Source:** SRC L191
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-002

### BR-DBT-010 — Debt movements have no category or payment method

- **Rule:** The transactions of a debt (origin debt: creation, repayment and increase) have no category and no payment method, because they are neither income nor expense (BR-DBT-002). On a debt movement that is no longer the latest of its accounts only note and tags can change (BR-TRX-011), and a category can never be given to it. Every other income and expense still requires both.
- **On violation:** The change is rejected.
- **Source:** DEC-088
- **Status:** assumed
- **Assumption:** Proposed by the team and approved by the product owner; the client has not described categories or payment methods for debts.
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-004, FR-TRX-026

### BR-DBT-011 — Bank borrowing is followed through its account

- **Rule:** Borrowing through a bank loan is a transfer from the loan account to the receiving account that generates the loan's fixed-installment plan for that amount over the loan's term; borrowing through a credit card is a cash advance with installments (FR-TRX-029). Neither creates a debt record, and the debt lists show debts with persons only.
- **On violation:** —
- **Source:** DEC-090
- **Status:** confirmed
- **Applies to:** FR-DBT-003, FR-DBT-005, FR-DBT-006

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-009 | Transactions | Latest-transaction rule. |
| BR-ACC-004 | Accounts | Negative balance rule. |
| FR-ACC-014 | Accounts | Installment plans for credit cards. |
| FR-ACC-015 | Accounts | Installment plans for loans. |
| FR-CUR-005 | Currencies | Conversion between currencies. |
| FR-CPT-001 | Counterparties | People involved in debts. |
