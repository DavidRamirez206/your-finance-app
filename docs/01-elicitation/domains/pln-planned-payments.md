# PLN — Planned payments & recurrence

> Requirements catalog for the planned payments and recurrence domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

One-time and recurring expected income and expenses, their recurrence rules, reminders, and turning
occurrences into transactions by confirming them. Installment plans (ACC) produce planned payments too.

## Functional requirements

### FR-PLN-001 — Create a planned payment

- **Statement:** The user can create a planned income or expense with name, description, category, account, amount, currency, payment method, payer or payee, frequency (one-time or recurring), payment date, reminder, recurrence (if recurring) and tags, after confirming.
- **Source:** SRC L229-258
- **Status:** confirmed
- **Rules:** BR-PLN-001, BR-PLN-002, BR-PLN-003, BR-PLN-004, BR-PLN-005, BR-PLN-006, BR-XCT-010
- **Screen notes:** UI-PLN-001
- **Depends on:** FR-CAT-007, FR-CPT-002, FR-TAG-005

### FR-PLN-002 — List and search planned payments

- **Statement:** The user can see all planned payments, search them with results updating while typing, and create a new one from the list.
- **Source:** SRC L93, L229
- **Status:** confirmed
- **Rules:** BR-XCT-012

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

- **Statement:** The user can confirm a due occurrence of a planned payment, which creates the corresponding transaction with the planned data. The amount can be adjusted at confirmation, in the currency it was planned in; the installment of a card, an advance or a loan is paid from the account the user chooses.
- **Source:** DEC-021, DEC-046, DEC-227
- **Status:** assumed
- **Assumption:** Confirmation is decided; adjusting the amount at confirmation is a team proposal (real bills often differ from the planned amount).
- **Rules:** BR-PLN-007, BR-PLN-010, BR-ACC-016, BR-TRX-015, BR-TRX-027
- **Screen notes:** UI-PLN-002

### FR-PLN-006 — Reminders

- **Statement:** The system shall remind the user of an occurrence according to the reminder chosen for the planned payment, at the planned-payment reminder time of the notification settings.
- **Source:** SRC L240; DEC-085
- **Status:** confirmed
- **Rules:** BR-PLN-006, BR-NOT-005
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

## Business rules

### BR-PLN-001 — Required data and limits

- **Rule:** Name (1–30 characters), category, account, amount (BR-TRX-001), currency, payment method, frequency and payment date are required. Description (up to 500 characters), payer or payee, and tags (up to 3) are optional. The only planned transfers are the shares of shared fixed expenses (DEC-144).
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

- **Rule:** The reminders are none, or one to three different ones among: on the due date, one day before, three days before, one week before (DEC-206). Each is sent once, on its day, at the planned-payment reminder time.
- **On violation:** an unknown reminder, a repeated one or more than three are refused and nothing changes.
- **Source:** SRC L240, DEC-206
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

- **Rule:** Planned payments generated by an installment plan show principal and interest, cannot have their amount, account or schedule edited, change only when they are paid ahead (BR-ACC-029), and disappear when the purchase that generated them is deleted.
- **On violation:** —
- **Source:** DEC-046
- **Status:** assumed
- **Assumption:** Team proposal to keep plans consistent with their calculation.
- **Applies to:** FR-PLN-003, FR-ACC-014, FR-ACC-015

### BR-PLN-013 — Deleting a confirmed installment

- **Rule:** The principal transfer and the interest expense of a confirmed installment are deleted together, never one alone: deleting either deletes both and returns the occurrence to pending. The deletion is allowed only when the two, taken together, are the latest non-deleted transactions of every account they affect; on the paying account the pair counts as one. Note, category and tags of each can still be changed (BR-TRX-011); no other field can, also while the pair is the latest of its accounts: to pay from another account the pair is deleted and the installment confirmed again.
- **On violation:** The deletion, or the change of another field, is rejected and nothing changes.
- **Source:** DEC-080, DEC-083
- **Status:** assumed
- **Assumption:** Team decision on how the latest-transaction rule (BR-TRX-010) applies to the two transactions of an installment.
- **Applies to:** FR-PLN-005, FR-ACC-014, FR-ACC-015, FR-TRX-027

### BR-PLN-014 — Name and data of an installment plan's planned payment

- **Rule:** The planned payment of an installment plan is named "<account name> · <detail>", where the detail is the note of the purchase or cash advance, or the name of its category when it has no note; without a detail, and for loans and mortgages, the name is the account name. The name has 1 to 30 characters: the detail is cut to fit, and it is left out with its separator when fewer than 1 character of it would fit. The amount is the total of the first installment and the payment method is bank transfer. The name is automatic until the user edits it: while automatic it is written again when the note or the category of the purchase changes and when the user's language changes (a default category gives its catalog name in that language, BR-CAT-007); a name edited by the user stays.
- **On violation:** —
- **Source:** DEC-081, DEC-083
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

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-003 | Transactions | Account types per type. |
| BR-TRX-005 | Transactions | Payment methods per type. |
| BR-ACC-016 | Accounts | How installments are recorded. |
| FR-NOT-003 | Notifications | Reminder delivery. |
