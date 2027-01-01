# DBT — Debts

> Requirements catalog for the debts domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Money lent to or borrowed from people, banks and credit cards: creation, debt records, due dates, the
active and closed lists, and how debts stay neutral to wealth. Debt records are transactions (TRX);
loan and credit card interest is in ACC.

## Functional requirements

### FR-DBT-001 — Record money lent

- **Statement:** The user can record money lent to a counterparty, with the account the money leaves, the amount, the currency and, if they want, a due date and a monthly interest, after confirming.
- **Source:** SRC L190-191
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-006, BR-DBT-007, BR-DBT-009, BR-XCT-010
- **Screen notes:** UI-DBT-001
- **Depends on:** FR-XCT-001

### FR-DBT-002 — Record money borrowed from a person

- **Statement:** The user can record money borrowed from a counterparty, with the account the money enters, the amount, the currency and, if they want, a due date and a monthly interest, after confirming.
- **Source:** SRC L190-192
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-005, BR-DBT-007, BR-DBT-009, BR-XCT-010
- **Screen notes:** UI-DBT-001

### FR-DBT-003 — Borrow through a bank loan or a credit card

- **Statement:** When borrowing from a bank loan or a credit card, the user chooses an existing loan or credit card account, or creates that account within the same flow and then continues. The loan or card balance decreases and the money enters the chosen account; the system generates the installment plan. No debt record is created (BR-DBT-011).
- **Source:** SRC L192; DEC-037, DEC-046, DEC-090, DEC-230
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-006, BR-DBT-011, BR-ACC-004
- **Depends on:** FR-ACC-001, FR-ACC-014, FR-ACC-015
- **Notes:** A loan disbursement is recorded as a transfer from the loan account; a credit card cash advance follows FR-TRX-029.

### FR-DBT-004 — Add a debt record

- **Statement:** The user can add a record to an active debt to repay it or to increase it, with the account money leaves or enters and the amount in the debt's currency, after confirming.
- **Source:** SRC L188
- **Status:** confirmed
- **Rules:** BR-DBT-001, BR-DBT-003, BR-DBT-004, BR-DBT-006, BR-DBT-009, BR-XCT-010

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

### FR-DBT-010 — Lend to a friend with a linked debt

- **Statement:** The user can record a lent debt with a friend as a linked debt; the friend receives it to accept or decline.
- **Source:** DEC-113, DEC-107
- **Status:** confirmed
- **Rules:** BR-DBT-012, BR-SHR-003

### FR-DBT-011 — Accept or decline a linked debt

- **Statement:** The friend can accept a linked debt, which then appears to them as a borrowed debt recorded in an account of theirs, or decline it, which deletes it.
- **Source:** DEC-113
- **Status:** confirmed
- **Rules:** BR-DBT-012, BR-DBT-013

### FR-DBT-012 — Repay a linked debt

- **Statement:** The borrower can record a repayment of a linked debt from one of their accounts, and the lender can record that they were paid into one of theirs; the other person confirms it by choosing their account, or rejects it.
- **Source:** DEC-113, DEC-252
- **Status:** confirmed
- **Rules:** BR-DBT-014

### FR-DBT-013 — Change a linked debt

- **Statement:** Either person can propose a change of amount, currency or due date of an accepted linked debt; it applies when the other accepts it.
- **Source:** DEC-113
- **Status:** confirmed
- **Rules:** BR-DBT-013

### FR-DBT-014 — Split an expense with friends

- **Statement:** —
- **Source:** DEC-209
- **Status:** withdrawn — covered by FR-GRP-006, which now also works with friends outside a group (DEC-209)

### FR-DBT-015 — Accept a share of a split expense

- **Statement:** —
- **Source:** DEC-209
- **Status:** withdrawn — covered by FR-GRP-006 (DEC-209)

### FR-DBT-016 — Settle what two people owe each other

- **Statement:** When the user owes a person and that person owes them in the same currency, the user can see the net amount and settle both sides with one payment of it, or only cancel what is owed both ways and leave the rest pending.
- **Source:** DEC-255
- **Status:** confirmed
- **Rules:** BR-DBT-017, BR-XCT-010
- **Screen notes:** UI-DBT-002

### FR-DBT-017 — Monthly interest of a debt

- **Statement:** The user can say what percentage a debt with a person or a company costs each month. The system shall calculate the interest of a month while it is typed and, on request, that of the next 6 months. The user can record the interest of a month as a transaction.
- **Source:** DEC-260
- **Status:** confirmed
- **Rules:** BR-DBT-018

### FR-DBT-018 — Forgive a debt

- **Statement:** Whoever lent can give up what is still owed, and whoever borrowed can say that it was given up, after confirming. It can be undone.
- **Source:** DEC-260
- **Status:** confirmed
- **Rules:** BR-DBT-019, BR-XCT-010

### FR-DBT-019 — Debts that already existed

- **Statement:** The user can record a debt with a person, a company or a bank as one that already existed, with what is still owed today, and delete it while it has no records.
- **Source:** DEC-270
- **Status:** confirmed
- **Rules:** BR-DBT-020, BR-DBT-001
- **Depends on:** FR-DBT-001, FR-DBT-002, FR-DBT-003

### FR-DBT-020 — Monthly insurance of a bank loan

- **Statement:** The user can give what the bank charges each month for the insurance of a loan.
- **Source:** DEC-272
- **Status:** confirmed
- **Rules:** BR-DBT-021
- **Depends on:** FR-DBT-003, FR-PLN-005

### FR-DBT-021 — Totals of the debts

- **Statement:** The system shall show the total the user owes and the total they are owed.
- **Source:** DEC-325
- **Status:** confirmed
- **Rules:** BR-DBT-022, BR-CUR-008
- **Depends on:** FR-DBT-005
- **Screen notes:** UI-DBT-003

### FR-DBT-022 — Reminders before the due date

- **Statement:** The system shall remind the user of each active debt before its due date or, of a bank loan, before the one of each of its installments, on the days and at the time the user chooses for that debt.
- **Source:** DEC-331
- **Status:** confirmed
- **Rules:** BR-DBT-023, BR-NOT-002, BR-NOT-005, BR-NOT-010, BR-NOT-014, BR-XCT-010
- **Depends on:** FR-DBT-001, FR-DBT-002, FR-NOT-003, FR-NOT-009
- **Screen notes:** UI-DBT-004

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

- **Rule:** A debt has a currency, by default the currency of the account chosen at creation. Every record is expressed in that currency; if the account's currency differs, the amount in the account is computed as in cross-currency transfers (FR-CUR-005), not typed, and its transaction keeps the amount of the debt (BR-TRX-027).
- **On violation:** —
- **Source:** SRC L188; DEC-036, DEC-227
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

- **Rule:** The due date is optional: a debt without one is never overdue and gives no notice. It is required only in a debt shared with a friend (BR-DBT-012) and in a part of a shared expense (BR-DBT-016). It cannot be earlier than the creation date, except in a debt that already existed (BR-DBT-020). An extension must set a date later than the current due date; a debt without one can take any from that day on.
- **On violation:** The date is rejected.
- **Source:** SRC L191; DEC-036, DEC-260, DEC-270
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

- **Rule:** Counterparty (or loan/credit card account), account, amount (BR-TRX-001) and currency are required. Money is not lent from a credit card, neither when the debt is created nor when it is increased: that is a cash advance, lent from the account it goes to. What a debt brings, borrowed or paid back, does not enter a credit card, which takes no incomes (BR-TRX-003); a card can only pay back what was borrowed.
- **On violation:** The debt or the record is not saved.
- **Source:** SRC L191; DEC-283, DEC-284
- **Status:** confirmed
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-004

### BR-DBT-010 — Debt movements have no category or payment method

- **Rule:** The transactions of a debt (origin debt: creation, repayment and increase) have no category and no payment method, because they are neither income nor expense (BR-DBT-002). On a debt movement that is no longer the latest of its accounts only note and tags can change (BR-TRX-011), and a category can never be given to it. Every other income and expense still requires both.
- **On violation:** The change is rejected.
- **Source:** DEC-088
- **Status:** assumed
- **Assumption:** Proposed by the team and approved by the product owner; the client has not described categories or payment methods for debts.
- **Applies to:** FR-DBT-001, FR-DBT-002, FR-DBT-004, FR-TRX-026

### BR-DBT-011 — Bank borrowing is followed through its account

- **Rule:** Borrowing through a bank loan is a transfer from the loan account to the receiving account that generates the loan's fixed-installment plan for that amount over the loan's term; borrowing through a credit card is a cash advance with installments (FR-TRX-029). Neither creates a debt record, and the debt lists show debts with persons only; beside them, the user sees what is owed on each credit card.
- **On violation:** —
- **Source:** DEC-090, DEC-230
- **Status:** confirmed
- **Applies to:** FR-DBT-003, FR-DBT-005, FR-DBT-006

### BR-DBT-012 — Linked debts

- **Rule:** A linked debt joins the lent debt of one user with the borrowed debt of a friend. Each records the movement in their own accounts, with their own category and note. Both see the amount, currency, due date, the repayments and the pending balance. Ending the friendship does not unlink it. When one of them deletes their data or profile, the other's debt stays as an ordinary debt with an unlinked counterparty. The debt keeps its currency; accounts in another currency convert at the rate of the day, editable, and the friend gets the currency when they do not have it (DEC-143). The debts that an accepted share of a split creates are a linked debt too, already accepted (DEC-219).
- **On violation:** —
- **Source:** DEC-113, DEC-106, DEC-143, DEC-219
- **Status:** confirmed
- **Applies to:** FR-DBT-010 to FR-DBT-013

### BR-DBT-013 — Accepting, declining and changing

- **Rule:** Accepting asks the borrower for the account where the money arrived and records it there. Declining deletes the debt and the lender's movement; when that movement is no longer the latest of its account, the debt stays as the lender's ordinary debt, with the friend as an unlinked counterparty, and the lender is told. A change of amount, currency or due date is pending until the other accepts it, and then applies to both under the latest-transaction rule; declined, nothing changes. An accepted change of amount is an adjustment, positive or negative, that does not touch recorded movements and cannot leave the pending balance below zero; the currency cannot change after acceptance (DEC-142). Neither party deletes the movements of a linked debt; corrections are adjustments or rejected repayments (DEC-149).
- **On violation:** The change is not applied.
- **Source:** DEC-113, DEC-124, DEC-142, DEC-149
- **Status:** confirmed
- **Applies to:** FR-DBT-011, FR-DBT-013

### BR-DBT-014 — Repayments of a linked debt

- **Rule:** The borrower records a repayment from their own account, or the lender records one into theirs (DEC-252); it needs a connection. It counts as a repayment for both from that moment. The person who did not record it confirms it by choosing the account where it arrived or the one it left, which records their movement, or rejects it, which reverts the repayment for both. A repayment cannot exceed the pending balance (BR-DBT-005). A rejected repayment whose movement is still the latest of its account is deleted; otherwise it stays as an ordinary expense of the borrower, or income of the lender, marked "Rejected repayment", without a category, and whoever recorded it is told (DEC-141).
- **On violation:** The repayment is not recorded.
- **Source:** DEC-113, DEC-141, DEC-252
- **Status:** confirmed
- **Applies to:** FR-DBT-012

### BR-DBT-016 — Split expenses

- **Rule:** —
- **On violation:** —
- **Source:** DEC-209
- **Status:** withdrawn — covered by BR-GRP-003 (DEC-209)

### BR-DBT-017 — Net between two people

- **Rule:** The net of a person is what they owe the user less what the user owes them, for each currency, counting active debts with people; bank loans and credit cards are left out. It exists only while there is something on both sides. Settling records a repayment of each debt in one account of the user in that currency, first those that bring money in and, in each side, those due first: all that is pending when the net is paid, or on each side the smaller of the two totals when only what is owed both ways is cancelled. The balance of the account changes by the net, or not at all. Linked debts among them follow BR-DBT-014: they need a connection and the other person confirms each repayment. Without linked debts all the repayments are recorded or none is; with them, what was recorded before a refusal stays and the user is told.
- **On violation:** Nothing is recorded.
- **Source:** DEC-255
- **Status:** confirmed
- **Applies to:** FR-DBT-016

### BR-DBT-020 — Debts that already existed

- **Rule:** The amount is what is still owed on the day it is recorded. The money that moved then is put into the account, or taken out of it, by the system in the same step as the movement of the debt: both cancel each other, so the balance does not change, whatever the account holds, no transaction is recorded, statistics count nothing and the latest transaction of the account stays the same. Its due date can be past, and one that is past already gives no notice. A bank loan has as its term the months left and its first installment one month after it is recorded. The debt has no note or tags and is not shared with a friend. It is deleted by itself, with its installments, while it has no records.
- **On violation:** The debt is not saved, or not deleted, and the user is told why.
- **Source:** DEC-270
- **Status:** confirmed; the past due date, the first installment and not sharing it are `assumed`
- **Applies to:** FR-DBT-019

### BR-DBT-021 — Insurance of a bank loan

- **Rule:** Optional, only in a bank loan, from 0.01 to the most a transaction can be (BR-TRX-001), the same every month. It is added to each installment and does not lower what is owed. Paying an installment records it as an expense in "Insurance", with the repayment and the interest: all of them or none, and they are deleted together (BR-PLN-013). Paying ahead (BR-ACC-029) leaves it as it is in each installment that remains.
- **On violation:** The loan is not recorded.
- **Source:** DEC-272
- **Status:** confirmed; that it is the same every month is `assumed`
- **Applies to:** FR-DBT-020

### BR-DBT-022 — What the totals of the debts count

- **Rule:** What the user owes is the outstanding amount of their active borrowed debts plus the negative balance of their credit card, loan and mortgage accounts, and the system says how much of it is in those accounts. What they are owed is the outstanding amount of their active lent debts. Each currency is added up and converted to the local currency with the latest rate (BR-CUR-006); one without a stored rate is left out and named (BR-CUR-008). Searching or filtering the debts does not change the totals.
- **On violation:** With nothing owed on either side there are no totals.
- **Source:** DEC-325
- **Status:** assumed
- **Assumption:** The product owner asked for the two totals; that credit cards, loans and mortgages count in what is owed is a proposal of the team.
- **Applies to:** FR-DBT-021

### BR-DBT-023 — Reminder options of a debt

- **Rule:** The reminders of a debt are none, or one to three different ones among: on the due date, one day before, three days before, one week before. While the user has not chosen, it is one day before. Each is sent once, on its day, at the time of the debt or, without one, at the time of debts (BR-NOT-005), if the debt is still active. The time of a debt is any minute of the day and holds for all its reminders. A reminder whose moment had passed when the debt was recorded, or when its due date, its reminders or their time were last set, is not sent. In a debt shared with a friend (BR-DBT-012) each person sets theirs. A debt without a due date and a closed one have none. In a bank loan they are about each pending installment instead of the loan, and an installment with some reminder that is still pending the day after its due date is asked about that day too, at the same time; of the last one, that day tells that the loan is overdue (BR-DBT-005).
- **On violation:** An unknown reminder, a repeated one, more than three, a time with seconds, or reminders for a debt that has none are refused and nothing changes.
- **Source:** DEC-331
- **Status:** confirmed; that it is one day before while nothing was chosen is `assumed`
- **Applies to:** FR-DBT-022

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

### BR-DBT-015 — Terms of a bank loan

- **Rule:** A bank loan (DEC-172) is owed to a bank saved by the user and has an interest rate from 0 to 100 % with up to four decimals, its rate type (EA, MV, NAMV) and a term of 1 to 480 months. Its fixed installments (D44, D46) start one month after it is recorded, and its due date is that of the last installment. Confirming an installment repays the debt by its principal and records its interest as an expense, and its insurance as another (BR-DBT-021); deleting them makes the installment pending and its principal owed again. While it has pending installments it is paid from them: confirming them (FR-PLN-005) or paying them ahead (BR-ACC-029).
- **On violation:** The loan is not recorded.
- **Source:** DEC-172, DEC-272, D44, D46
- **Status:** confirmed
- **Applies to:** FR-DBT-003

### BR-DBT-018 — Monthly interest

- **Rule:** From 0.01 to 100 % a month, with up to four decimals (DEC-275). Each month costs that percentage of what is still owed, and interest never earns interest. The months fall on the day the debt was created, or on the last one of a month without it. Interest does not change what is owed: when it is paid, it is an expense for whoever borrowed and an income for whoever lent. A bank loan has its own terms (BR-DBT-015) and a debt shared with a friend has no interest.
- **On violation:** The debt is not saved.
- **Source:** DEC-260
- **Status:** assumed
- **Assumption:** Simple interest over what is owed, and that it is recorded apart from the debt, are team proposals; the monthly percentage and the 6 months are from the product owner.
- **Applies to:** FR-DBT-017

### BR-DBT-019 — Forgiven debts

- **Rule:** What is still owed becomes 0, the debt closes and keeps how much was forgiven. No account changes, and it counts neither as an expense nor as an income. Undoing it makes that amount owed again. A bank loan, a debt shared with a friend and a part of a shared expense are not forgiven this way (BR-DBT-013, FR-GRP-008).
- **On violation:** The debt does not change.
- **Source:** DEC-260
- **Status:** assumed
- **Assumption:** That a forgiven debt does not count as an expense follows from "debts neither create nor destroy wealth" (SRC L193).
- **Applies to:** FR-DBT-018
