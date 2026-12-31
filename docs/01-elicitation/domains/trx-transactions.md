# TRX — Transactions

> Requirements catalog for the transactions domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Recording income, expenses and transfers; their details; the transaction history with search and
filters; viewing, editing and deleting under the latest-transaction rule; installments on credit card
expenses and cash advances. Balance protection is in ACC, the installment engine in ACC, offline
upload in XCT.

## Functional requirements

### FR-TRX-001 — Record an income

- **Statement:** The user can record an income with an amount, an account and a category, plus the optional details in FR-TRX-005 to FR-TRX-009 and FR-TRX-012. The amount can be typed in any of the user's currencies. The system asks for confirmation before saving.
- **Source:** SRC L95-119; DEC-030, DEC-227
- **Status:** confirmed
- **Rules:** BR-TRX-001, BR-TRX-002, BR-TRX-003, BR-TRX-007, BR-TRX-027, BR-TRX-029, BR-XCT-010
- **Screen notes:** UI-TRX-004, UI-TRX-005, UI-HOM-008
- **Notes:** Transactions have no status field (DEC-030).

### FR-TRX-002 — Record an expense

- **Statement:** The user can record an expense with an amount, an account and a category, plus the optional details in FR-TRX-005 to FR-TRX-009. The amount can be typed in any of the user's currencies. The system asks for confirmation before saving.
- **Source:** SRC L95-119; DEC-030, DEC-227
- **Status:** confirmed
- **Rules:** BR-TRX-001, BR-TRX-002, BR-TRX-003, BR-TRX-007, BR-TRX-008, BR-TRX-027, BR-TRX-029, BR-ACC-004, BR-ACC-005, BR-XCT-010
- **Screen notes:** UI-TRX-004, UI-TRX-005, UI-HOM-008

### FR-TRX-003 — Record a transfer

- **Statement:** The user can record a transfer of an amount from one account to another, with its payment method, plus the optional note and tags. The system asks for confirmation before saving.
- **Source:** SRC L99, L109; DEC-030
- **Status:** confirmed
- **Rules:** BR-TRX-001, BR-TRX-002, BR-TRX-004, BR-TRX-007, BR-TRX-008, BR-TRX-024, BR-ACC-004, BR-ACC-005, BR-XCT-010
- **Screen notes:** UI-TRX-004
- **Depends on:** FR-CUR-005

### FR-TRX-004 — Enter the amount with arithmetic

- **Statement:** The user can enter the transaction amount by typing an arithmetic expression that is evaluated to the amount.
- **Source:** SRC L101, L111
- **Status:** confirmed
- **Rules:** BR-TRX-001
- **Screen notes:** UI-TRX-005
- **Depends on:** FR-XCT-001

### FR-TRX-005 — Note

- **Statement:** The user can add a note to a transaction.
- **Source:** SRC L113
- **Status:** confirmed
- **Rules:** BR-XCT-004

### FR-TRX-006 — Tags

- **Statement:** The user can attach up to 3 tags to a transaction, choosing them from the tag list (where a new tag can be created) and removing them after confirming.
- **Source:** SRC L114
- **Status:** confirmed
- **Rules:** BR-TRX-006
- **Screen notes:** UI-TAG-001
- **Depends on:** FR-TAG-001, FR-TAG-002, FR-TAG-005

### FR-TRX-007 — Payer or payee

- **Statement:** The user can set the payer of an income or the payee of an expense, choosing from the counterparties already registered or registering a new one.
- **Source:** SRC L115
- **Status:** confirmed
- **Depends on:** FR-CPT-001, FR-CPT-002

### FR-TRX-008 — Payment method

- **Statement:** The user must set the payment method of every transaction, from the methods its type and its account allow. The system shall set it when there is only one and suggest the debit card for an expense of an account that has it. When the account has more than one, the user must say which one paid.
- **Source:** SRC L117; DEC-042, DEC-049, DEC-178, DEC-235, DEC-280
- **Status:** confirmed
- **Rules:** BR-TRX-005, BR-TRX-026, BR-TRX-028

### FR-TRX-009 — Warranty period

- **Statement:** The user can set a warranty period in months on an expense, or none.
- **Source:** SRC L118
- **Status:** confirmed
- **Rules:** BR-WAR-001
- **Screen notes:** UI-WAR-001
- **Depends on:** FR-WAR-001

### FR-TRX-010 — Date and time set by the system

- **Statement:** The system shall set the date and time of recording of every transaction; the user never enters or changes them. The user can say that a transaction happened on an earlier day; when nothing is said, it happened when it was recorded.
- **Source:** SRC L116; DEC-010, DEC-258
- **Status:** confirmed
- **Rules:** BR-TRX-007, BR-TRX-030

### FR-TRX-011 — Choose the account

- **Statement:** The user chooses the account (or, for a transfer, the source and destination accounts) from a searchable list that only contains the account types allowed for the transaction type.
- **Source:** SRC L103, L109
- **Status:** confirmed
- **Rules:** BR-TRX-003, BR-XCT-012
- **Depends on:** FR-ACC-007

### FR-TRX-012 — Gross amount of an income

- **Statement:** The user can record the gross amount of an income in addition to the net amount credited to the account.
- **Source:** DEC-026
- **Status:** confirmed
- **Rules:** BR-TRX-023

### FR-TRX-013 — Transaction history

- **Statement:** The user can see every transaction, newest first, loaded progressively. Each item shows category, account, note, amount, date and, optionally, the running balance.
- **Source:** SRC L63-66, L194
- **Status:** confirmed
- **Rules:** BR-TRX-025
- **Screen notes:** UI-TRX-001, UI-TRX-002

### FR-TRX-014 — Search transactions

- **Statement:** The user can search the history by one or more words, with results updating while typing.
- **Source:** SRC L64, L450; DEC-024
- **Status:** confirmed
- **Rules:** BR-TRX-018, BR-XCT-012

### FR-TRX-015 — Show the running balance

- **Statement:** The user can choose to show, for each transaction, the running balance of its account.
- **Source:** SRC L64, L66
- **Status:** confirmed
- **Rules:** BR-TRX-017
- **Screen notes:** UI-TRX-001

### FR-TRX-016 — Show planned payments in the history

- **Statement:** The user can choose to include upcoming planned payment occurrences in the history, distinguished from transactions and without affecting balances.
- **Source:** SRC L64
- **Status:** confirmed
- **Screen notes:** UI-TRX-001
- **Depends on:** FR-PLN-002

### FR-TRX-017 — Rolling period filter

- **Statement:** The user can filter the history to the last 7 days, 30 days, 12 weeks, 6 months or 1 year.
- **Source:** SRC L72
- **Status:** confirmed
- **Screen notes:** UI-TRX-003

### FR-TRX-018 — Calendar period filter with navigation

- **Statement:** The user can filter the history by today, this week, this month or this year, and move to the previous or next period of the same kind.
- **Source:** SRC L74; DEC-196, DEC-289
- **Status:** confirmed
- **Rules:** BR-TRX-020
- **Screen notes:** UI-TRX-003

### FR-TRX-019 — Custom date range filter

- **Statement:** The user can filter the history by a range between two chosen dates.
- **Source:** SRC L76
- **Status:** confirmed
- **Rules:** BR-TRX-019
- **Screen notes:** UI-TRX-003

### FR-TRX-020 — Account filter

- **Statement:** The user can filter the history by all accounts or by a selection of accounts, chosen from a searchable list.
- **Source:** SRC L78-80
- **Status:** confirmed
- **Rules:** BR-XCT-012
- **Screen notes:** UI-TRX-003

### FR-TRX-021 — Transaction kind filter

- **Statement:** The user can filter the history by one of: none, no transfers, or from planned payments.
- **Source:** SRC L82; DEC-031
- **Status:** confirmed
- **Rules:** BR-TRX-021
- **Screen notes:** UI-TRX-003

### FR-TRX-022 — Combined, immediate filters

- **Statement:** The period, account and kind filters can be combined, and every change applies immediately.
- **Source:** SRC L78, L84
- **Status:** confirmed
- **Screen notes:** UI-TRX-003

### FR-TRX-023 — Keep the history filters

- **Statement:** The system shall keep the history filters between visits within a session, as BR-TRX-016 describes.
- **Source:** SRC L20, L194
- **Status:** confirmed
- **Rules:** BR-TRX-016

### FR-TRX-024 — View a transaction

- **Statement:** The user can open a transaction to see all its data and, from there, edit it within what BR-TRX-010 and BR-TRX-011 allow.
- **Source:** DEC-003
- **Status:** confirmed
- **Screen notes:** UI-TRX-006

### FR-TRX-025 — Edit the latest transaction

- **Statement:** The user can edit every field of a transaction that is the latest of all the accounts it affects, after confirming.
- **Source:** SRC L125-128; DEC-002, DEC-003
- **Status:** confirmed
- **Rules:** BR-TRX-008, BR-TRX-009, BR-TRX-010, BR-TRX-012, BR-XCT-010

### FR-TRX-026 — Edit note, category and tags of any transaction

- **Statement:** The user can edit the note, category and tags of any transaction, including those that are no longer the latest, after confirming.
- **Source:** DEC-003
- **Status:** confirmed
- **Rules:** BR-TRX-011, BR-TRX-014, BR-XCT-010

### FR-TRX-027 — Delete the latest transaction

- **Statement:** The user can delete a transaction that is the latest of all the accounts it affects, after confirming.
- **Source:** SRC L125-128; DEC-002, DEC-003
- **Status:** confirmed
- **Rules:** BR-TRX-008, BR-TRX-009, BR-TRX-010, BR-TRX-013, BR-XCT-010

### FR-TRX-028 — Installments on a credit card expense

- **Statement:** When an expense is recorded on a credit card account, the user sets the number of installments; with more than one, the system generates the installment plan.
- **Source:** SRC L192; DEC-044, DEC-046
- **Status:** confirmed
- **Rules:** BR-TRX-022
- **Depends on:** FR-ACC-014

### FR-TRX-029 — Cash advance with installments

- **Statement:** The user can record a cash advance as a transfer from a credit card account to another account, setting the number of installments; with more than one, the system generates the installment plan and shows it before the user confirms.
- **Source:** SRC L192; DEC-044, DEC-046, DEC-174, DEC-230
- **Status:** confirmed
- **Rules:** BR-TRX-022, BR-ACC-004
- **Depends on:** FR-ACC-014

### FR-TRX-030 — Repeat a transaction

- **Statement:** The user can start a new transaction with the data of one they recorded: type, amount, accounts, category, note, tags, payer or payee and payment method. It is a new transaction of the moment it is recorded and does not change the first one. An account or a category that is no longer offered is chosen again.
- **Source:** DEC-259
- **Status:** confirmed
- **Rules:** BR-TRX-007, BR-TRX-030

### FR-TRX-031 — Record money that comes back from an expense

- **Statement:** The user can record that all or part of an expense they recorded was refunded, or that the credit card gave cashback for it.
- **Source:** DEC-263
- **Status:** confirmed
- **Rules:** BR-TRX-031, BR-TRX-009, BR-ACC-026

### FR-TRX-032 — Interest of a card purchase

- **Statement:** The user can say, in each credit card purchase, whether it has interest.
- **Source:** DEC-264, DEC-271
- **Status:** confirmed
- **Rules:** BR-TRX-032
- **Depends on:** FR-TRX-028

### FR-TRX-033 — Cost of a transfer

- **Statement:** The user can give, with a new transfer or cash advance, what was charged for making it, and the system shall record it as an expense.
- **Source:** DEC-269
- **Status:** confirmed
- **Rules:** BR-TRX-033, BR-TRX-009
- **Depends on:** FR-TRX-003

### FR-TRX-034 — Cashback of a credit card

- **Statement:** The user can record what the bank credited to a credit card as cashback for its purchases.
- **Source:** DEC-273
- **Status:** confirmed
- **Rules:** BR-TRX-034, BR-TRX-009, BR-ACC-026

## Business rules

### BR-TRX-001 — Amount

- **Rule:** The amount is required, greater than 0 and at most 999,999,999.99, with two decimals. Totals and balances can exceed that maximum.
- **On violation:** The amount is rejected.
- **Source:** SRC L101; DEC-007
- **Status:** confirmed
- **Applies to:** FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-004

### BR-TRX-002 — Required data per transaction type

- **Rule:** Income and expense require amount, account, category and payment method. A transfer requires amount, source account, destination account and payment method. Note, tags, counterparty, warranty and gross amount are optional.
- **On violation:** The transaction is not saved and the missing data is indicated.
- **Source:** SRC L103, L109, L113-118
- **Status:** confirmed
- **Applies to:** FR-TRX-001, FR-TRX-002, FR-TRX-003

### BR-TRX-003 — Account types per transaction type

- **Rule:** Income accepts general, cash, checking, savings, bonus, insurance, investment, loan and mortgage accounts. Expense accepts general, cash, checking, credit card, savings, bonus, insurance, investment, loan and mortgage accounts. A transfer accepts any account type on either side. The money that comes back from an expense goes to the account of the expense, credit cards included, and is not an income (BR-TRX-031). The only income of a credit card is its cashback (BR-TRX-034).
- **On violation:** Disallowed accounts are not offered.
- **Source:** SRC L103; DEC-011, DEC-273
- **Status:** assumed
- **Assumption:** The income and expense lists are decided; allowing every type in transfers is a team proposal (paying a credit card or a loan is a transfer to it).
- **Applies to:** FR-ACC-002, FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-011, FR-PLN-001

### BR-TRX-004 — Transfer accounts differ

- **Rule:** The source and destination accounts of a transfer must be different.
- **On violation:** The transfer is not saved.
- **Source:** SRC L109
- **Status:** confirmed
- **Applies to:** FR-TRX-003

### BR-TRX-005 — Payment methods per transaction type

- **Rule:** Income and transfer accept cash and bank transfer. Expense accepts cash, bank transfer, debit card, credit card, mobile payment and web payment. Of those, the account of an income or an expense decides which ones are offered: a cash account, cash; a checking account, bank transfer; a credit card account, credit card (BR-TRX-026); any other account, cash and bank transfer. An account with a debit card offers it too for an expense (BR-TRX-028). A transaction being edited can keep the method it has while it stays in its account.
- **On violation:** Disallowed methods are not offered.
- **Source:** SRC L117; DEC-042, DEC-178, DEC-235
- **Status:** confirmed
- **Applies to:** FR-TRX-008, FR-PLN-001

### BR-TRX-006 — Tags per transaction

- **Rule:** A transaction has 0 to 3 distinct tags.
- **On violation:** A fourth tag cannot be added; the same tag cannot be added twice.
- **Source:** SRC L114
- **Status:** confirmed
- **Applies to:** FR-TRX-006, FR-PLN-001

### BR-TRX-007 — Transaction timestamp

- **Rule:** The timestamp is assigned when the transaction is recorded, stored in UTC and shown in the device time zone. It cannot be set or edited by the user; editing a transaction keeps its original timestamp. Offline recording follows BR-XCT-007.
- **On violation:** —
- **Source:** SRC L116; DEC-010, DEC-014
- **Status:** assumed
- **Assumption:** Keeping the original timestamp on edit is a team proposal; it preserves the order on which the latest-transaction rule depends.
- **Applies to:** FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-010

### BR-TRX-008 — Balance check on every change

- **Rule:** Creating, editing or deleting a transaction is allowed only if every affected account still satisfies BR-ACC-004 afterwards. Deleting an income or the incoming side of a transfer is a change too.
- **On violation:** The operation is rejected; nothing is saved.
- **Source:** SRC L128, L130
- **Status:** confirmed
- **Applies to:** FR-TRX-002, FR-TRX-003, FR-TRX-025, FR-TRX-027

### BR-TRX-009 — Latest transaction of an account

- **Rule:** The transactions of an account are ordered by timestamp and, for equal timestamps, by recording order. The latest transaction of an account is its last non-deleted transaction in that order. A transfer belongs to the order of both its accounts and can be the latest of one, both or neither. The order is that of recording, kept by the system, never the day the user says it happened (BR-TRX-030). A transaction paid by debit card is of the account the card takes the money from; a credit card has its own balance and its own latest transaction.
- **On violation:** —
- **Source:** SRC L125-128; DEC-002
- **Status:** confirmed
- **Applies to:** FR-TRX-025, FR-TRX-027

### BR-TRX-010 — Full edits and deletion only for the latest

- **Rule:** A transaction can be fully edited or deleted only if it is the latest transaction of every account it affects (both accounts for a transfer). After a deletion, the previous transaction of each account becomes its latest.
- **On violation:** Full editing and deletion are not offered; only BR-TRX-011 applies.
- **Source:** SRC L125-128; DEC-002, DEC-003
- **Status:** confirmed
- **Applies to:** FR-TRX-024, FR-TRX-025, FR-TRX-027

### BR-TRX-011 — Older transactions: note, category and tags only

- **Rule:** On a transaction that is not the latest of every account it affects, only note, category and tags can change.
- **On violation:** Other fields cannot be edited.
- **Source:** DEC-003
- **Status:** confirmed
- **Applies to:** FR-TRX-024, FR-TRX-026

### BR-TRX-012 — Editing amounts or accounts

- **Rule:** When an edit changes the amount, type or accounts of a transaction, the system reverts the original effect on every account and applies the new one in a single operation; BR-TRX-008 is checked on the result. A transaction can move to another account only if it would also be the latest there.
- **On violation:** The edit is rejected and nothing changes.
- **Source:** DEC-003
- **Status:** assumed
- **Assumption:** The revert-then-apply behavior is decided; requiring the transaction to be the latest of the new account too is a team proposal that keeps the rule consistent.
- **Applies to:** FR-TRX-025

### BR-TRX-013 — Soft delete

- **Rule:** A deleted transaction is kept but excluded from balances, history, search, statistics and budgets. Deletion cannot be undone by the user.
- **On violation:** —
- **Source:** DEC-003
- **Status:** assumed
- **Assumption:** Soft delete is decided; not offering an undo is a team proposal, since a restore could break the latest-transaction order.
- **Applies to:** FR-TRX-027

### BR-TRX-014 — Recalculation after reclassifying

- **Rule:** Changing the category or tags of a transaction updates every statistic and budget of the periods that include it.
- **On violation:** —
- **Source:** DEC-003
- **Status:** confirmed
- **Applies to:** FR-TRX-026

### BR-TRX-015 — Derived transactions follow the same rules

- **Rule:** Debt records and transactions created by confirming planned payments or installments are transactions in every respect, including BR-TRX-009 to BR-TRX-013.
- **On violation:** —
- **Source:** SRC L186; DEC-002
- **Status:** confirmed
- **Applies to:** FR-DBT-004, FR-PLN-005, FR-ACC-014

### BR-TRX-016 — Filter persistence

- **Rule:** History filters stay as the user left them when leaving and returning to the history, and are cleared when the app is started. When the history is opened from an account detail, it opens filtered by that account, and that filter is cleared on returning to the account detail.
- **On violation:** —
- **Source:** SRC L20, L194
- **Status:** confirmed
- **Applies to:** FR-TRX-023, FR-ACC-008

### BR-TRX-017 — Running balance

- **Rule:** The running balance of a transaction is the balance of its account right after it, following the order in which they happened (BR-TRX-030). For a transfer, it is shown for the account the history is filtered by, or for the source account when no account filter applies.
- **On violation:** —
- **Source:** SRC L64
- **Status:** assumed
- **Assumption:** The definition is from the source; the choice of account for transfers is a team proposal.
- **Applies to:** FR-TRX-015

### BR-TRX-018 — Transaction search fields

- **Rule:** Transaction search looks in note, category and subcategory names, account name, counterparty name and tag names, with the matching rules of BR-XCT-012.
- **On violation:** —
- **Source:** SRC L64; DEC-024
- **Status:** confirmed
- **Applies to:** FR-TRX-014

### BR-TRX-019 — Custom range

- **Rule:** The start date must not be later than the end date. Both dates are included.
- **On violation:** The range is not applied.
- **Source:** SRC L76
- **Status:** confirmed
- **Applies to:** FR-TRX-019

### BR-TRX-020 — Calendar periods

- **Rule:** Days and weeks use the device time zone; weeks start on Monday. Months start on the month start day (BR-SET-004); years start on January 1. Previous/next move by one unit of the selected kind.
- **On violation:** —
- **Source:** SRC L74; DEC-022
- **Status:** assumed
- **Assumption:** Monday as first day of the week and January 1 as start of the year are team proposals.
- **Applies to:** FR-TRX-018, FR-HOM-012

### BR-TRX-021 — Transaction kind filter meaning

- **Rule:** "None" shows every transaction; "no transfers" hides transfers; "from planned payments" shows only transactions created by confirming planned payments. Exactly one option is selected; the default is "none".
- **On violation:** —
- **Source:** SRC L82; DEC-031
- **Status:** confirmed
- **Applies to:** FR-TRX-021

### BR-TRX-022 — Number of installments

- **Rule:** Installments are asked only for expenses on credit card accounts and cash advances. The number is 1 to 60; by default, the one the card remembers (BR-ACC-037), or 1.
- **On violation:** The value is rejected.
- **Source:** SRC L192; DEC-046, DEC-295
- **Status:** confirmed
- **Applies to:** FR-TRX-028, FR-TRX-029

### BR-TRX-023 — Gross amount

- **Rule:** The gross amount is optional, applies only to income, and must be greater than or equal to the net amount and at most 999,999,999.99.
- **On violation:** The value is rejected.
- **Source:** DEC-026
- **Status:** confirmed
- **Applies to:** FR-TRX-012

### BR-TRX-024 — Transfers have no category

- **Rule:** Transfers have no category; reclassification on transfers covers note and tags only.
- **On violation:** —
- **Source:** SRC L109
- **Status:** assumed
- **Assumption:** The source asks for category only on income and expense.
- **Applies to:** FR-TRX-003, FR-TRX-026

### BR-TRX-025 — History order

- **Rule:** The history lists transactions from newest to oldest by timestamp, ties by recording order, newest first. Movements recorded at the same instant follow the order of the account they were paid from.
- **On violation:** —
- **Source:** SRC L63, L66; DEC-285
- **Status:** assumed
- **Assumption:** Implied by "latest transactions"; not stated explicitly.
- **Applies to:** FR-TRX-013

### BR-TRX-026 — Credit card payment method and credit card accounts

- **Rule:** An expense on a credit card account always has payment method "credit card", set by the system. The payment method "credit card" is allowed only on expenses recorded on credit card accounts.
- **On violation:** The method cannot be changed on credit card accounts and is not offered on other accounts.
- **Source:** SRC L117, L192; DEC-049
- **Status:** confirmed
- **Applies to:** FR-TRX-008, FR-TRX-028, FR-PLN-001

### BR-TRX-027 — Amount typed in another currency

- **Rule:** The amount of an income or an expense can be typed in any of the user's currencies. The transaction is recorded in the account's currency, with the amount computed from the rate stored for the day (BR-CUR-005) and within the bounds of the account, and it keeps the amount typed and its currency, both bound by BR-TRX-001. Nothing more is kept when what was typed is already in the account's currency. A transfer has no typed currency of its own (FR-CUR-005), and an income with a gross amount is typed in the account's currency.
- **On violation:** Without a stored rate between the two currencies the transaction cannot be saved, and the user is told which rate is missing.
- **Source:** DEC-173, DEC-179, DEC-227
- **Status:** confirmed
- **Applies to:** FR-TRX-001, FR-TRX-002, FR-TRX-025, FR-PLN-005, FR-DBT-001, FR-DBT-002, FR-DBT-004

### BR-TRX-028 — Debit card payment method

- **Rule:** The payment method "debit card" is allowed only on expenses of savings, checking and general accounts. It is offered to the user on the ones a debit card of theirs spends from (BR-ACC-027), and what was recorded with it stays valid when the card is removed. The expense keeps which card paid: the only one of the account or, with several, the one the user says; without the card, when it is removed or moved, the method stays. A card that is not of the account never stops the expense, which is recorded without it.
- **On violation:** The transaction is not saved and the user is told which accounts pay by debit card.
- **Source:** DEC-235, DEC-247, DEC-280, DEC-310
- **Status:** confirmed
- **Applies to:** FR-TRX-002, FR-TRX-008, FR-TRX-025, FR-PLN-001

### BR-TRX-029 — Usual account and payment method

- **Rule:** A new income or expense that is not started from an account begins with the account of the last one of its type that the user recorded by hand, without counting charges and fees (BR-TRX-033), while that account can still be used for it. From that same account, an expense or income begins with the payment method of that last one, unless the account suggests its debit card (BR-TRX-028). The user can change both.
- **On violation:** —
- **Source:** DEC-240
- **Status:** confirmed
- **Applies to:** FR-TRX-001, FR-TRX-002

### BR-TRX-030 — Day a transaction happened

- **Rule:** The day a transaction happened is optional: from 30 days before the day it is recorded up to that day, both included, in the time zone it is recorded in; without it, it happened when it was recorded. It gives the transaction its place in the history, the running balance, the statistics, the budgets and the charts, its exchange rate, the start of its installments and the start of its warranty. It never changes the timestamp of BR-TRX-007 nor the order of BR-TRX-009: the latest transaction of an account is the last one recorded, whatever its day, and the balance is checked as it is now.
- **On violation:** the transaction is not saved; the user is told which days can be chosen.
- **Source:** DEC-258
- **Status:** confirmed
- **Applies to:** FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-010, FR-TRX-025

### BR-TRX-031 — Money that comes back from an expense

- **Rule:** A refund or a cashback belongs to one expense recorded by the user, by hand or from a planned payment. It goes to the account the expense left, credit cards included, in its currency, from 0.01 up to what has not come back yet; an expense can have several. It is recorded with the timestamp of its recording, so it becomes the latest transaction of the account (BR-TRX-009): the expense can be edited in every field or deleted only after its refunds are deleted, and a refund can be deleted only while it is the latest. A refund is never edited: its category and note are those of its expense and follow it. The expense counts for what did not come back, on the day it happened, in statistics, budgets and group budgets, and the refund is not income. What comes back to a credit card lowers first what is still owed of its expense: its pending installments, which are calculated again on the same dates for the pending principal minus the refund, and then what of it was charged without them. When it is more than that, the rest lowers the other debts of the card, on their same dates too, in the order in which a payment ahead does (BR-ACC-044), and what is left after all of them is in favor of the user. Deleting the refund returns them all. An expense divided with other people cannot be refunded, nor an expense with a refund divided.
- **On violation:** nothing is recorded; the user is told which of these cases it is.
- **Source:** DEC-263, DEC-307
- **Status:** assumed
- **Assumption:** The product owner approved the refund and the cashback; the treatment of the pending installments and of divided expenses is a team proposal.
- **Applies to:** FR-TRX-031, FR-TRX-025, FR-TRX-026, FR-TRX-027

### BR-TRX-032 — Interest of a card movement

- **Rule:** An expense on a credit card account with more than one installment has the interest of the card unless the user says it is free of it; its plan has then principal only (BR-ACC-013 with rate 0), whatever the rate of the card. With one installment it has none unless the user says the card charges it, or the card remembers that it does (BR-ACC-037): it then has a plan of one installment. A cash advance always has the interest of the card, also in one installment. No other transaction has interest. What was recorded before DEC-271 stays as it was.
- **On violation:** The transaction is not saved.
- **Source:** DEC-264, DEC-271, DEC-295
- **Status:** confirmed
- **Applies to:** FR-TRX-032, FR-TRX-028

### BR-TRX-033 — How the cost of a transfer is recorded

- **Rule:** The cost is optional, from 0.01, in the currency of the source account. It is an expense on that account, on the day and with the note of the transfer, in the category of charges and fees, and with one installment on a credit card. Both movements are recorded or none is. The cost is recorded first, so the transfer is the latest transaction of its accounts and can be edited or deleted; taking the transfer back right after recording it takes back both, and later each one is deleted on its own, the transfer first. A transfer with a joint account has no cost field.
- **On violation:** Nothing is recorded, and the user is told why.
- **Source:** DEC-269
- **Status:** assumed
- **Assumption:** The product owner approved the field; the category, the order and leaving joint accounts out are team proposals.
- **Applies to:** FR-TRX-033

### BR-TRX-034 — How the cashback of a card is recorded

- **Rule:** From 0.01 to the most a transaction can be (BR-TRX-001), in the currency of the card, on a credit card only. It is an income in "Refunds", now, as the newest transaction of the card; what the card owes and what its statement asks for are lowered, and the balance can end in favor of the user. Its amount is not edited: it is deleted while it is the latest and recorded again. Its note, category and tags can change. The cashback of one purchase is recorded in that purchase instead (BR-TRX-031) and is not an income.
- **On violation:** Nothing is recorded, and the user is told why.
- **Source:** DEC-273
- **Status:** assumed
- **Assumption:** The product owner approved recording it; that it counts as income, its category and that it is not edited are team proposals.
- **Applies to:** FR-TRX-034

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L64 | The history loads progressively (lazy loading). | performance |
| SRC L84 | Filters apply instantly without leaving the filter panel. | performance, UX |
| SRC L128 | Edits never leave balances inconsistent, as in a banking app. | data integrity |
| SRC L450 | Search results update while typing. | performance |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-ACC-004 | Accounts | Negative balance rule. |
| BR-ACC-005 | Accounts | Per-account check. |
| FR-ACC-014 | Accounts | Installment plans. |
| FR-CUR-005 | Currencies | Cross-currency transfers. |
| FR-XCT-001 | Cross-cutting | Amount expressions. |
| BR-XCT-007 | Cross-cutting | Offline timestamps. |
| BR-XCT-012 | Cross-cutting | Search matching. |
| BR-SET-004 | Settings | Month start day. |
