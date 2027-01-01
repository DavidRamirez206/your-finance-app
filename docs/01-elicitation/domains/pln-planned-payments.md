# PLN — Planned payments & recurrence

> Requirements catalog for the planned payments and recurrence domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

One-time and recurring expected income, expenses and transfers between accounts, their recurrence rules, reminders, and turning
occurrences into transactions by confirming them. Installment plans (ACC) produce planned payments too.

## Functional requirements

### FR-PLN-001 — Create a planned payment

- **Statement:** The user can create a planned income or expense with name, description, category, account, amount, currency, payment method, payer or payee, frequency (one-time or recurring), payment date, reminders with their time, recurrence (if recurring) and tags, after confirming.
- **Source:** SRC L229-258
- **Status:** confirmed
- **Rules:** BR-PLN-001, BR-PLN-002, BR-PLN-003, BR-PLN-004, BR-PLN-005, BR-PLN-006, BR-XCT-010
- **Screen notes:** UI-PLN-001
- **Depends on:** FR-CAT-007, FR-CPT-002, FR-TAG-005

### FR-PLN-002 — List and search planned payments

- **Statement:** The user can see all planned payments, search them with results updating while typing, and create a new one from the list.
- **Source:** SRC L93, L229
- **Status:** confirmed
- **Rules:** BR-XCT-012, BR-PLN-020

### FR-PLN-003 — Edit a planned payment

- **Statement:** The user can edit a planned payment, after confirming.
- **Source:** SRC L260
- **Status:** confirmed
- **Rules:** BR-PLN-001, BR-PLN-009, BR-XCT-010

### FR-PLN-004 — Delete a planned payment

- **Statement:** The user can delete a planned payment after confirming. For a recurring one, deletion removes all future occurrences; occurrences already confirmed remain as transactions.
- **Source:** SRC L260; DEC-021
- **Status:** confirmed
- **Rules:** BR-PLN-008, BR-XCT-010

### FR-PLN-005 — Confirm an occurrence

- **Statement:** The user can confirm a due occurrence of a planned payment, which creates the corresponding transaction with the planned data. The amount can be adjusted at confirmation, in the currency it was planned in, and the account can be another one (FR-PLN-012); the installment of a card, an advance or a loan is paid from the account the user chooses.
- **Source:** DEC-021, DEC-046, DEC-227
- **Status:** assumed
- **Assumption:** Confirmation is decided; adjusting the amount at confirmation is a team proposal (real bills often differ from the planned amount).
- **Rules:** BR-PLN-007, BR-PLN-010, BR-ACC-016, BR-TRX-015, BR-TRX-027
- **Screen notes:** UI-PLN-002

### FR-PLN-006 — Reminders

- **Statement:** The system shall remind the user of an occurrence according to the reminder chosen for the planned payment, at the time of the planned payment or, without one, at the planned-payment reminder time of the notification settings, once more the day after its date when it is still pending, and let them start paying or skipping it, or postpone the reminder, from the reminder itself.
- **Source:** SRC L240; DEC-085, DEC-266, DEC-311, DEC-318
- **Status:** confirmed
- **Rules:** BR-PLN-006, BR-NOT-005, BR-NOT-009, BR-NOT-013
- **Depends on:** FR-NOT-003

### FR-PLN-007 — Recurrence

- **Statement:** The user can define the recurrence of a recurring planned payment: daily, weekly, monthly or yearly repetition, and how it ends.
- **Source:** SRC L241-257
- **Status:** confirmed
- **Rules:** BR-PLN-004, BR-PLN-005
- **Screen notes:** UI-PLN-001

### FR-PLN-008 — Skip an occurrence

- **Statement:** The user can skip a due occurrence without creating a transaction.
- **Source:** DEC-021, DEC-050, DEC-220
- **Status:** confirmed
- **Rules:** BR-PLN-012

### FR-PLN-009 — Shared fixed expense

- **Statement:** The owner of a joint account can create a shared fixed expense: a planned payment charged to that account and split among its members in equal parts or by an amount per person.
- **Source:** DEC-114, DEC-117
- **Status:** confirmed
- **Rules:** BR-PLN-015, BR-PLN-016, BR-PLN-017

### FR-PLN-010 — Pay one's share of a shared fixed expense

- **Statement:** Each member receives their share as a planned transfer of their own, from one of their accounts to the joint account, and confirms it.
- **Source:** DEC-114
- **Status:** confirmed
- **Rules:** BR-PLN-015, BR-ACC-020

### FR-PLN-011 — Who paid

- **Statement:** The system shall show every member, for each occurrence of a shared fixed expense, which members already paid their share.
- **Source:** DEC-114
- **Status:** confirmed
- **Rules:** BR-PLN-015

### FR-PLN-012 — Choose the account at confirmation

- **Statement:** The user can choose, when confirming an occurrence, an account other than the planned one, and how it is paid there.
- **Source:** DEC-261
- **Status:** confirmed
- **Rules:** BR-PLN-018, BR-PLN-010, BR-TRX-009
- **Screen notes:** UI-PLN-002

### FR-PLN-013 — Planned transfer

- **Statement:** The user can plan a transfer between two accounts, one-time or recurring, with the same dates, reminders, confirmation and skipping as any planned payment.
- **Source:** DEC-262
- **Status:** confirmed
- **Rules:** BR-PLN-019, BR-PLN-002, BR-PLN-004 to BR-PLN-009
- **Screen notes:** UI-PLN-001, UI-PLN-002

## Business rules

### BR-PLN-001 — Required data and limits

- **Rule:** Name (1–30 characters), category, account, amount (BR-TRX-001), currency, payment method, frequency and payment date are required. Description (up to 500 characters), payer or payee, and tags (up to 3) are optional. A planned transfer has its own data (BR-PLN-019).
- **On violation:** The planned payment is not saved.
- **Source:** SRC L229-258; DEC-023
- **Status:** assumed
- **Assumption:** The source lists the fields without saying which are optional or their lengths.
- **Applies to:** FR-PLN-001, FR-PLN-003

### BR-PLN-002 — Payment date

- **Rule:** The payment date cannot be earlier than the day the planned payment is created.
- **On violation:** The date is rejected.
- **Source:** SRC L239
- **Status:** confirmed
- **Applies to:** FR-PLN-001

### BR-PLN-003 — Account types, categories and payment methods

- **Rule:** Account types follow BR-TRX-003, categories BR-CAT-008 and payment methods BR-TRX-005, according to whether the planned payment is an income or an expense.
- **On violation:** Disallowed options are not offered.
- **Source:** SRC L232-236
- **Status:** confirmed
- **Applies to:** FR-PLN-001

### BR-PLN-004 — Recurrence rules

- **Rule:** Daily: every N days. Weekly: every N weeks, on one or more weekdays (at least one; default the payment date's weekday). Monthly: every N months, either on day D (1–31) or on the first, second, third or fourth given weekday of the month. Yearly: every N years. N is 1–99. In monthly-by-day, a month without day D uses its last day, and the user is told of this when choosing D > 28; a yearly payment of February 29 falls on February 28 in the years without it.
- **On violation:** The recurrence is not saved.
- **Source:** SRC L242-254; DEC-257 (replaces the skipped months of SRC L251)
- **Status:** confirmed
- **Notes:** The weekday default is a team proposal.
- **Applies to:** FR-PLN-001, FR-PLN-007

### BR-PLN-005 — End of recurrence

- **Rule:** A recurrence ends never, on a date later than the day it is created or edited, or after a number of occurrences between 1 and 99.
- **On violation:** The end condition is rejected.
- **Source:** SRC L255-257
- **Status:** confirmed
- **Applies to:** FR-PLN-001, FR-PLN-007

### BR-PLN-006 — Reminder options

- **Rule:** The reminders are none, or one to three different ones among: on the due date, one day before, three days before, one week before (DEC-206). Each is sent once, on its day, at the time of the planned payment or, without one, at the planned-payment reminder time (BR-NOT-005). The time of a planned payment is any minute of the day and holds for all its reminders; a shared fixed expense has none. An occurrence with at least one reminder that is still pending the day after its due date is reminded once more that day, at the same time, unless it is of a shared fixed expense. A reminder whose moment had passed when the reminders or the time were last set is not sent. The installments of a bank loan are reminded as their debt says (BR-DBT-023).
- **On violation:** an unknown reminder, a repeated one, more than three, or a time with seconds are refused and nothing changes.
- **Source:** SRC L240, DEC-206, DEC-311, DEC-318, DEC-331
- **Status:** confirmed
- **Applies to:** FR-PLN-001, FR-PLN-006

### BR-PLN-007 — Confirmation validations

- **Rule:** Confirming an occurrence applies every rule of recording a transaction, including BR-ACC-004. An occurrence can be confirmed at any time, including before its due date. Unconfirmed occurrences stay pending.
- **On violation:** The confirmation is rejected and the occurrence stays pending.
- **Source:** DEC-021
- **Status:** assumed
- **Assumption:** Allowing early confirmation is a team proposal.
- **Applies to:** FR-PLN-005

### BR-PLN-008 — Confirmed occurrences

- **Rule:** An occurrence that became a transaction cannot be deleted through the planned payment; it is managed as a transaction.
- **On violation:** —
- **Source:** SRC L260; DEC-021
- **Status:** confirmed
- **Applies to:** FR-PLN-004

### BR-PLN-009 — Effect of editing

- **Rule:** Editing a planned payment changes its pending and future occurrences only; confirmed occurrences are not affected.
- **On violation:** —
- **Source:** SRC L260
- **Status:** assumed
- **Assumption:** Team proposal consistent with BR-PLN-008.
- **Applies to:** FR-PLN-003

### BR-PLN-010 — Currency different from the account

- **Rule:** The currency of a planned payment is any of the user's, by default the account's. When they differ, the amount is converted at confirmation as in cross-currency transfers (FR-CUR-005), and the transaction keeps the planned amount and its currency (BR-TRX-027).
- **On violation:** —
- **Source:** SRC L235; DEC-227
- **Status:** confirmed
- **Applies to:** FR-PLN-005

### BR-PLN-011 — Installment planned payments

- **Rule:** Planned payments generated by an installment plan show principal and interest, cannot have their amount, account or schedule edited, change only when they are paid ahead (BR-ACC-029, BR-ACC-044) or, in a credit card, when the bank charged another amount (BR-ACC-046), when the purchase gets a refund (BR-TRX-031), the user says that it is paid in others (BR-ACC-041, BR-ACC-042, BR-ACC-043) or charged in another way (BR-ACC-037), or the rate or the days of the card change (BR-ACC-015, BR-ACC-034), and disappear when the purchase that generated them is deleted.
- **On violation:** —
- **Source:** DEC-046, DEC-298, DEC-299, DEC-300, DEC-301, DEC-303
- **Status:** assumed
- **Assumption:** Team proposal to keep plans consistent with their calculation.
- **Applies to:** FR-PLN-003, FR-ACC-014, FR-ACC-015

### BR-PLN-013 — Deleting a confirmed installment

- **Rule:** The principal, the interest expense and, in a bank loan, the insurance expense (BR-DBT-021) of a confirmed installment are deleted together, never one alone: deleting any deletes all and returns the occurrence to pending; in a bank loan the principal is owed again. The deletion is allowed only when all of them, taken together, are the latest non-deleted transactions of every account they affect; on the paying account the pair counts as one. Note, category and tags of each can still be changed (BR-TRX-011); no other field can, also while the pair is the latest of its accounts: to pay from another account the pair is deleted and the installment confirmed again. An installment paid with the rest of its credit card is deleted with everything that payment recorded (BR-ACC-045).
- **On violation:** The deletion, or the change of another field, is rejected and nothing changes.
- **Source:** DEC-080, DEC-083, DEC-301
- **Status:** assumed
- **Assumption:** Team decision on how the latest-transaction rule (BR-TRX-010) applies to the two transactions of an installment.
- **Applies to:** FR-PLN-005, FR-ACC-014, FR-ACC-015, FR-TRX-027

### BR-PLN-014 — Name and data of an installment plan's planned payment

- **Rule:** The planned payment of an installment plan is named "<account name> · <detail>", where the detail is the note of the purchase or cash advance, or the name of its category when it has no note; without a detail, for loans and mortgages, and for what a credit card already owed (BR-ACC-041) when the user did not name it, the name is the account name. The name has 1 to 30 characters: the detail is cut to fit, and it is left out with its separator when fewer than 1 character of it would fit. The amount is the total of the first installment and the payment method is bank transfer. The name is automatic until the user edits it: while automatic it is written again when the note or the category of the purchase changes and when the user's language changes (a default category gives its catalog name in that language, BR-CAT-007); a name edited by the user stays.
- **On violation:** —
- **Source:** DEC-081, DEC-083, DEC-297
- **Status:** assumed
- **Assumption:** Team decision; the source does not say how these planned payments are named.
- **Applies to:** FR-ACC-014, FR-ACC-015

### BR-PLN-012 — Skipped occurrences

- **Rule:** A skipped occurrence is kept as skipped, creates no transaction and is no longer pending. Skipping asks for confirmation. The remaining occurrences, and an end "after N occurrences", count skipped ones as used. Only the owner of a shared fixed expense skips one of its occurrences, for every member, and it is an online write (DEC-220).
- **On violation:** —
- **Source:** DEC-050, DEC-220
- **Status:** assumed
- **Assumption:** Skipping is decided; counting skipped occurrences toward "after N occurrences" is a team proposal.
- **Applies to:** FR-PLN-008

### BR-PLN-015 — Shares of a shared fixed expense

- **Rule:** The shares add up exactly to the expense's amount. In equal parts, the amount is divided among the members, and the cents left go one each to the members in order of seniority, the owner first (100.00 among 3 → 33.34, 33.33, 33.33). By amount per person, the owner sets each share. Each share is a planned transfer of its member, with that member's reminders, confirmed by that member (BR-ACC-022). A share is a planned transfer of the member from one of their accounts, chosen when accepting it and changeable, with the expense's date and the member's reminder time; confirming it is an online write (DEC-144). The expense is in its joint account's currency, and its members are the members of the account (DEC-146). Accepting a share and changing its source account are online writes too (DEC-147).
- **On violation:** The plan is not saved.
- **Source:** DEC-114, DEC-125, DEC-144, DEC-146, DEC-147
- **Status:** confirmed
- **Applies to:** FR-PLN-009, FR-PLN-010

### BR-PLN-016 — Payments of the plan

- **Rule:** The plan takes effect when it is saved; nobody approves it. Any member of the joint account can record the payment of an occurrence from the joint account; it is an ordinary outflow (BR-ACC-019) and adds its entry to the activity (FR-SHR-007). The owner sets a default category of theirs; another member recording the payment chooses one of theirs, remembered for them. The payment's reminder reaches every member; the first payment closes the occurrence and cancels the others' reminders (DEC-145). The payment reminder always falls on the payment date (DEC-146). Without a category of the expense, whoever records the payment, the owner included, chooses one of their own (DEC-148).
- **On violation:** —
- **Source:** DEC-114, DEC-117, DEC-126, DEC-145, DEC-146, DEC-148
- **Status:** confirmed
- **Applies to:** FR-PLN-009

### BR-PLN-017 — Changes and departures

- **Rule:** Only the owner changes amount, split, recurrence or date; changes apply from the next occurrence and every member is told. When a member leaves or deletes their data, an equal split is recalculated among the remaining members, and an amount-per-person share passes to the owner, who can adjust it. Shares already confirmed do not change. Every member is told when the owner creates, changes or deletes it (DEC-146). When the owner leaves the joint account or deletes their data or profile, the expense passes to the account's new owner with a category of theirs: the one they last paid it with; otherwise, for a default category, their category of the same default entry; otherwise none until they choose one, which they are asked to do; every member is told (DEC-148).
- **On violation:** —
- **Source:** DEC-114, DEC-146, DEC-148
- **Status:** confirmed
- **Applies to:** FR-PLN-009

### BR-PLN-018 — Another account at confirmation

- **Rule:** The account proposed is the planned one. The user can choose any other enabled account that accepts the type of the planned payment (BR-TRX-003), or, for a transfer, one that follows BR-PLN-019. The planned payment keeps its own account for the next occurrences. The payment method stays as planned when the chosen account offers it; otherwise it is the only one it offers, its debit card or a bank transfer, in that order, and the user can change it. In an account of another currency BR-PLN-010 applies. The transaction becomes the latest of the chosen account, by order of recording (BR-TRX-009). The handling fee of a card is always charged where the card says (BR-ACC-030); shared fixed expenses follow BR-PLN-016.
- **On violation:** The confirmation is rejected and the occurrence stays pending.
- **Source:** DEC-261
- **Status:** confirmed
- **Applies to:** FR-PLN-012

### BR-PLN-019 — Planned transfer

- **Rule:** It has a source account and a different destination account, and neither category, payer or payee nor split. The source is not a credit card, a loan or a mortgage; the destination can be one, which pays it. The amount is in the currency of the source; when the destination uses another one, what arrives is calculated at confirmation (FR-CUR-005). It is paid in cash from or to a cash account (from a checking account, by bank transfer), and by bank transfer otherwise. It is neither an income nor an expense, so it counts in no statistic. An account that a planned transfer goes to counts as used (BR-ACC-009), and disabling it ends the transfer as it ends any planned payment of the account.
- **On violation:** The planned transfer is not saved.
- **Source:** DEC-262
- **Status:** assumed
- **Assumption:** That a card cannot be the source is a team proposal: it would be a cash advance, which asks for installments each time (FR-TRX-029).
- **Applies to:** FR-PLN-013

### BR-PLN-020 — Amount of an occurrence

- **Rule:** The amount of an occurrence is that of its planned payment. An installment has its own: its principal, its interest and its insurance. Where a single amount stands for a whole plan of installments, it is that of its next pending one.
- **On violation:** —
- **Source:** DEC-320
- **Status:** confirmed
- **Applies to:** FR-PLN-002, FR-HOM-011, FR-HOM-015, FR-TRX-016

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-003 | Transactions | Account types per type. |
| BR-TRX-005 | Transactions | Payment methods per type. |
| BR-ACC-016 | Accounts | How installments are recorded. |
| FR-NOT-003 | Notifications | Reminder delivery. |
