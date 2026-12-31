# PLN — Planned payments & recurrence: specification

> Detailed specification of the planned payments and recurrence domain.
> Requirements: `../01-elicitation/domains/pln-planned-payments.md`.

## 1. Overview

A planned payment is an expected income, expense or transfer between accounts, one-time or recurring. Its recurrence produces
occurrences; each occurrence stays pending until the user confirms it (creating a transaction) or skips
it. Installment plans from ACC produce planned payments too, with fixed amounts and schedule.

Depends on: TRX, ACC, CAT, CPT, TAG, CUR, NOT. Feeds: HOM (upcoming card), STA (outlook), TRX history.

## 2. Entities

### Planned payment

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| type | income, expense or transfer | enum | yes | — | — | user |
| name | Name | text | yes | 1–30 | — | user |
| description | Description | text | no | ≤ 500 | empty | user |
| category | Category | reference | yes, except a transfer | matches type (BR-CAT-008) | — | user |
| account | Account | reference | yes | type allowed (BR-TRX-003) | — | user |
| destinationAccount | Where a planned transfer goes | reference | transfers | another account (BR-PLN-019) | — | user |
| amount | Amount | money | yes | BR-TRX-001 | — | user |
| currency | Currency | currency code | yes | user's currencies | account currency | user |
| paymentMethod | Payment method | enum | yes | BR-TRX-005, BR-TRX-026, BR-TRX-028 | the only one of the account, or its debit card for an expense | user / system |
| counterparty | Payer / payee | reference | no | — | none | user |
| tags | Tags | references | no | 0–3 | none | user |
| frequency | one-time or recurring | enum | yes | — | one-time | user |
| paymentDate | First (or only) due date | date | yes | ≥ creation day (BR-PLN-002) | — | user |
| reminders | Reminder offsets | 0 to 3 enums | yes | BR-PLN-006 | on the due date | user |
| reminderTime | Time of its reminders | time | no | BR-PLN-006; never on a shared fixed expense | none: the time of the type (BR-NOT-005) | user |
| recurrence | Recurrence rule | structure | if recurring | BR-PLN-004, BR-PLN-005 | — | user |
| installmentPlan | Installment plan that generated it | reference | no | set by ACC (BR-PLN-011) | none | system |

### Recurrence rule

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| unit | day, week, month, year | enum | yes | — | — | user |
| every | Interval N | integer | yes | 1–99 | 1 | user |
| weekdays | Days of week (weekly) | set | weekly | ≥ 1 of Sun–Sat | paymentDate's weekday | user |
| monthlyMode | by day or by ordinal weekday | enum | monthly | — | by day | user |
| monthDay | Day D (monthly by day) | integer | if by day | 1–31 | paymentDate's day | user |
| ordinal + weekday | first–fourth + weekday (monthly) | enum | if by ordinal | — | — | user |
| end | never, until date, after count | enum | yes | — | never | user |
| untilDate | End date | date | if until date | > creation/edit day | — | user |
| count | Number of occurrences | integer | if after count | 1–99 | — | user |

### Occurrence

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| plannedPayment | Parent | reference | yes | — | — | system |
| dueDate | Due date | date | yes | generated | — | system |
| state | pending, confirmed, skipped | enum | yes | section 3 | pending | system |
| transaction | Created transaction | reference | if confirmed | — | — | system |
| principal / interest | Split (installments only) | money | installments | from ACC | — | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Pending: occurrence generated
    Pending --> Confirmed: user confirms (transaction created)
    Pending --> Skipped: user skips
    Confirmed --> Pending: its transaction is deleted
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| Pending | Confirmed | confirm | BR-PLN-007 validations pass | transaction recorded with origin "planned payment" |
| Pending | Skipped | skip | confirmation | no transaction (BR-PLN-012) |
| Confirmed | Pending | the transaction is deleted (FR-TRX-027) | — | occurrence pending again |

## 4. Domain invariants

- BR-PLN-008 — A confirmed occurrence is managed as a transaction, never deleted through the planned payment.
- BR-PLN-009 — Edits affect pending and future occurrences only.
- BR-PLN-011 — Installment occurrences keep the amounts and dates computed by ACC.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| ReminderDue | moment of a reminder reached for a pending occurrence | NOT (planned payments type) |
| OccurrenceConfirmed | confirmation | TRX, STA |

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-PLN-001 — Create a planned payment

**Description:** The user defines an expected income or expense, one-time or recurring.

**Actor:** user · **Trigger:** creating a planned payment

**Preconditions**
- None.

**Main flow**
1. The user picks income or expense and fills the fields (section 2).
2. The system validates (BR-PLN-001, BR-PLN-002, BR-PLN-003; recurrence BR-PLN-004, BR-PLN-005; reminder BR-PLN-006).
3. The system asks to confirm (BR-XCT-010) and saves; it generates occurrences from the payment date.

**Alternative and error flows**
- **A1 — Invalid field**: rejected with the field indicated.

**Postconditions**
- Pending occurrences exist; upcoming ones appear on the home card and, optionally, in the history.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 | — | BR-PLN-001 |
| amount | money | yes | 0.01–999,999,999.99 | — | BR-PLN-001 |
| currency | currency code | yes | user's currencies; the account's when split among its members (BR-PLN-015) | the account's | BR-PLN-010 |
| account, category, paymentMethod | references / enum | yes | by type | — | BR-PLN-003 |
| paymentDate | date | yes | ≥ today | — | BR-PLN-002 |
| reminders | enums | yes | none, or 1 to 3 different ones among on the due date, 1 day before, 3 days before, 1 week before | on the due date | BR-PLN-006 |
| reminderTime | time | no | any minute, 00:00–23:59 | none: the time of the notification settings | BR-PLN-006 |
| recurrence | structure | if recurring | BR-PLN-004, BR-PLN-005 | — | BR-PLN-004 |

**Acceptance criteria**

- **AC-PLN-001-01 — One-time expense (BR-PLN-001)**
  Given today 2026-03-10
  When the user creates "Insurance" expense of 300,000.00 from "Checking", category "Insurance", bank transfer, one-time on 2026-03-20, and confirms
  Then one pending occurrence due 2026-03-20 exists
- **AC-PLN-001-02 — Date in the past (BR-PLN-002)**
  Given today 2026-03-10
  When the payment date is 2026-03-09
  Then it is rejected; 2026-03-10 is accepted
- **AC-PLN-001-03 — Account types by type (BR-PLN-003)**
  Given an income planned payment
  When the user chooses the account
  Then credit card accounts are not offered
- **AC-PLN-001-04 — Monthly on day 31 (BR-PLN-004)**
  Given payment date 2026-01-31, monthly every 1 month on day 31
  When occurrences are generated
  Then the first four are 2026-01-31, 2026-02-28, 2026-03-31 and 2026-04-30, and the user was told that months without day 31 are paid on their last day
- **AC-PLN-001-05 — Ends after a count (BR-PLN-005)**
  Given weekly every 2 weeks on Monday and Thursday from Monday 2026-03-09, ending after 3 occurrences
  When occurrences are generated
  Then they are 2026-03-09, 2026-03-12 and 2026-03-23
- **AC-PLN-001-06 — Reminder options (BR-PLN-006)**
  Given a planned payment
  When the user chooses the reminder
  Then exactly none, on the due date, 1 day before, 3 days before and 1 week before are offered
- **AC-PLN-001-07 — Name length (BR-PLN-001)**
  Given a planned payment
  When the name has 31 characters
  Then it is rejected
- **AC-PLN-001-08 — Confirmation (BR-XCT-010)**
  Given a planned payment filled in
  When the user declines the confirmation
  Then nothing is created
- **AC-PLN-001-09 — Planned in another currency (BR-PLN-010)**
  Given "Checking" in COP and a rate of the day of 1 USD = 4,000.00 COP
  When the user plans "Hosting" at 100.00 USD from "Checking"
  Then 400,000.00 COP is shown as what it would be today, and the planned payment is 100.00 USD
- **AC-PLN-001-10 — A payment saved before the last-day rule (BR-PLN-004)**
  Given a payment of every 31st whose occurrences are 2026-03-31, 2026-05-31 and 2026-07-31
  When its occurrences are completed on 2026-06-10
  Then 2026-06-30 and 2026-08-31 are added, 2026-04-30 is not, and one that ends after 3 occurrences gets none
- **AC-PLN-001-11 — Monthly on day 29 (BR-PLN-004)**
  Given a payment of every 29th from 2027-01-29, and another from 2028-01-29
  When occurrences are generated
  Then the first falls on 2027-02-28 and 2027-03-29, and the second on 2028-02-29 and 2028-03-29

**Edge cases**
- Monthly by ordinal: "second Tuesday" from 2026-03-10 gives 2026-03-10, 2026-04-14, 2026-05-12.
- Every 99 years is valid.

**Assumptions**
- Optional fields and lengths (BR-PLN-001) are team proposals.

**Traceability:** FR-PLN-001 · BR-PLN-001, BR-PLN-002, BR-PLN-003, BR-PLN-004, BR-PLN-005, BR-PLN-006, BR-PLN-010, BR-XCT-010 · DEC-227 · SRC L229-258

### FR-PLN-002 — List and search planned payments

**Description:** All planned payments, searchable while typing.

**Actor:** user · **Trigger:** opening planned payments

**Preconditions**
- None.

**Main flow**
1. The system lists planned payments by next pending due date, showing name, the amount of that date (BR-PLN-020), account and next date.
2. The user searches (BR-XCT-012) by name, description, category, account or counterparty.

**Alternative and error flows**
- **A1 — None**: empty state offering to create one.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-PLN-002-01 — Order by next date**
  Given "Rent" next due 2026-04-01 and "Internet" next due 2026-03-15
  When the list opens on 2026-03-10
  Then "Internet" is first
- **AC-PLN-002-02 — Search (BR-XCT-012)**
  Given "Rent" and "Internet"
  When the user types "rent"
  Then only "Rent" is listed
- **AC-PLN-002-03 — Each installment with its own amount (BR-PLN-020)**
  Given a purchase of 1,200,000.00 in 3 installments that go down, of 424,000.00, 416,000.00 and 408,000.00, with the first one paid
  When the planned payments are listed
  Then it shows 416,000.00, that of its next date, and its detail says the amount of each date

**Edge cases**
- Planned payments with no pending occurrence left are listed last as finished.

**Traceability:** FR-PLN-002 · BR-XCT-012, BR-PLN-020 · DEC-320 · SRC L93, L229

### FR-PLN-003 — Edit a planned payment

**Description:** Changes apply to pending and future occurrences only.

**Actor:** user · **Trigger:** editing

**Preconditions**
- Not an installment planned payment (BR-PLN-011).

**Main flow**
1. The user changes fields; the system validates (BR-PLN-001), asks to confirm (BR-XCT-010).
2. The system regenerates pending and future occurrences; confirmed and skipped ones stay (BR-PLN-009).

**Alternative and error flows**
- **A1 — Installment** (BR-PLN-011): amount, account and schedule cannot change.

**Postconditions**
- Existing transactions are unchanged.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| fields of FR-PLN-001 | — | — | same | current | BR-PLN-001, BR-PLN-009 |

**Acceptance criteria**

- **AC-PLN-003-01 — Future only (BR-PLN-009)**
  Given "Rent" 1,500,000.00 monthly with January and February confirmed
  When the user changes the amount to 1,600,000.00 in March and confirms
  Then January and February transactions stay at 1,500,000.00 and March onwards are 1,600,000.00
- **AC-PLN-003-02 — Invalid edit (BR-PLN-001)**
  Given "Rent"
  When the user empties the name
  Then the edit is rejected
- **AC-PLN-003-03 — Installment locked (BR-PLN-011)**
  Given an installment planned payment
  When the user tries to change its amount
  Then it is not allowed
- **AC-PLN-003-04 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes

**Edge cases**
- Changing the recurrence recomputes future dates from the next pending occurrence.
- An edit that keeps the payment date is accepted even if that date has passed; a changed payment date cannot be earlier than the day of the edit (BR-PLN-002).

**Assumptions**
- Future-only effect (BR-PLN-009) is a team proposal.

**Traceability:** FR-PLN-003 · BR-PLN-001, BR-PLN-009, BR-XCT-010 · SRC L260

### FR-PLN-004 — Delete a planned payment

**Description:** Deleting removes pending and future occurrences; confirmed ones remain as transactions.

**Actor:** user · **Trigger:** deleting

**Preconditions**
- Not an installment planned payment (its life follows the plan).

**Main flow**
1. The user asks to delete; the system asks to confirm (BR-XCT-010).
2. The system removes the planned payment and its pending and future occurrences; confirmed occurrences' transactions stay (BR-PLN-008).

**Alternative and error flows**
- None.

**Postconditions**
- Transactions from confirmed occurrences keep origin "planned payment".

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| plannedPayment | reference | yes | — | — | BR-PLN-008 |

**Acceptance criteria**

- **AC-PLN-004-01 — Confirmed remain (BR-PLN-008)**
  Given "Gym" monthly with 3 confirmed occurrences
  When the user deletes "Gym" and confirms
  Then the 3 transactions remain and no future "Gym" occurrence exists
- **AC-PLN-004-02 — Confirmation (BR-XCT-010)**
  Given "Gym"
  When the user declines the confirmation
  Then it still exists

**Edge cases**
- The "from planned payments" history filter still lists those 3 transactions.

**Traceability:** FR-PLN-004 · BR-PLN-008, BR-XCT-010 · DEC-021 · SRC L260

### FR-PLN-005 — Confirm an occurrence

**Description:** Confirming creates the transaction; the amount can be adjusted.

**Actor:** user · **Trigger:** confirming a pending occurrence

**Preconditions**
- The occurrence is pending.

**Main flow**
1. The system proposes the planned data; the user may adjust the amount, in the currency it was planned in (not for installments), and, for installments, picks the paying account (BR-ACC-016).
2. When the account is in another currency, the system computes what is recorded in it with the rate of the day and shows it with that rate; for an installment, the principal and the interest separately (BR-PLN-010).
3. The system validates as a new transaction (BR-PLN-007).
4. On confirmation it records the transaction (origin planned payment, BR-TRX-015) and marks the occurrence confirmed.

**Alternative and error flows**
- **A1 — Insufficient balance** (BR-PLN-007): rejected; the occurrence stays pending.
- **A2 — No stored rate, or less than 0.01 in the account's currency** (BR-TRX-027): rejected; the occurrence stays pending.
- **A3 — No account that can pay an installment**: the user is told that they need one.

**Postconditions**
- The transaction is the latest of its account and follows every transaction rule. In an account of another currency it keeps the confirmed amount and its currency (BR-TRX-027).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.99 | planned amount | BR-PLN-007 |
| payingAccount | reference | installments | allowed for transfers | the planned one, except for installments | BR-ACC-016, BR-PLN-018 |

**Acceptance criteria**

- **AC-PLN-005-01 — Confirm with adjusted amount (BR-PLN-007)**
  Given "Electricity" planned at 120,000.00 from "Checking" with 500,000.00
  When the user confirms it at 134,500.00
  Then an expense of 134,500.00 is recorded and "Checking" has 365,500.00
- **AC-PLN-005-02 — Early confirmation (BR-PLN-007)**
  Given an occurrence due 2026-03-20 and today 2026-03-15
  When the user confirms it
  Then the transaction is recorded with today's time
- **AC-PLN-005-03 — Insufficient balance (BR-PLN-007)**
  Given "Checking" 100,000.00 and "Rent" 1,500,000.00 planned from it
  When the user confirms "Rent"
  Then it is rejected and stays pending
- **AC-PLN-005-04 — Installment split (BR-ACC-016)**
  Given an installment occurrence of 424,000.00 (400,000.00 principal, 24,000.00 interest) for "Visa"
  When the user confirms it paying from "Checking"
  Then a transfer of 400,000.00 to "Visa" and an expense of 24,000.00 in "Loans, interest" are recorded
- **AC-PLN-005-05 — Same rules as any transaction (BR-TRX-015)**
  Given a confirmed "Rent" expense followed by a newer expense in the same account
  When the user opens the "Rent" expense
  Then only note, category and tags can be edited
- **AC-PLN-005-06 — Deleting a confirmed installment deletes both transactions (BR-PLN-013)**
  Given an installment confirmed from "Checking" as a transfer of 400,000.00 to "Visa" and an expense of 24,000.00, with no later transaction in either account
  When the user deletes the interest expense (or the transfer)
  Then both are deleted, "Checking" has 424,000.00 more, the debt of "Visa" grows by 400,000.00 and the occurrence is pending again
- **AC-PLN-005-07 — Not the latest in an affected account (BR-PLN-013)**
  Given the confirmed installment of AC-PLN-005-06 and a later expense on "Visa" (or on "Checking")
  When the user deletes the transfer or the interest expense
  Then it is rejected, both transactions remain and the occurrence stays confirmed
- **AC-PLN-005-08 — Note, category and tags stay editable (BR-PLN-013, BR-TRX-011)**
  Given the confirmed installment of AC-PLN-005-06
  When the user changes the note of the interest expense
  Then the note is saved and nothing else changes
- **AC-PLN-005-09 — No other field of a confirmed installment can change (BR-PLN-013)**
  Given the confirmed installment of AC-PLN-005-06, still the latest of both accounts
  When the user tries to change the account or the amount of the transfer or of the interest expense
  Then it is rejected; deleting the pair and confirming the installment again from "Savings" records both transactions on "Savings"
- **AC-PLN-005-10 — Installment paid from an account in another currency (BR-PLN-010)**
  Given the first installment of AC-ACC-014-01 (principal 400,000.00 COP, interest 24,000.00 COP), the account "Dollars" with 1,000.00 USD and a rate of 4,000 COP per USD
  When the user confirms it from "Dollars"
  Then 106.00 USD (100.00 of principal and 6.00 of interest) is shown before confirming, "Dollars" has 894.00 USD and the debt of the card goes down by 400,000.00 COP
- **AC-PLN-005-11 — Planned amount in another currency (BR-PLN-010)**
  Given "Hosting" planned at 100.00 USD from "Checking" in COP with 1,000,000.00 and a rate of 4,000 COP per USD
  When the user confirms it
  Then 400,000.00 COP is shown before confirming, "Checking" has 600,000.00 and the transaction keeps 100.00 USD
- **AC-PLN-005-12 — Adjusted in its own currency (BR-PLN-010, BR-TRX-027)**
  Given the "Hosting" of AC-PLN-005-11
  When the user confirms it at 110.00 USD
  Then an expense of 440,000.00 COP that keeps 110.00 USD is recorded and "Checking" has 560,000.00

**Edge cases**
- Deleting the created transaction returns the occurrence to pending.
- The note of the created transaction is the planned payment's description or, without one, its name.

**Assumptions**
- Adjusting the amount at confirmation is a team proposal.

**Traceability:** FR-PLN-005 · BR-PLN-007, BR-PLN-010, BR-ACC-016, BR-TRX-015, BR-TRX-027 · DEC-021, DEC-046, DEC-227

### FR-PLN-006 — Reminders

**Description:** Pending occurrences are reminded per the chosen offsets, at the time of the planned payment or of the type.

**Actor:** system · **Trigger:** the moment of a reminder reached

**Preconditions**
- Planned payments notification type on.

**Main flow**
1. On each reminder day (BR-PLN-006), at the time of the planned payment or, without one, at the planned-payment reminder time (09:00 by default, BR-NOT-005), in the user's time zone, if the occurrence is still pending, the system notifies.
2. The day after the due date, at the same time, if it is still pending the system asks whether it was paid (received, for an income), once.

**Alternative and error flows**
- None.

**Postconditions**
- One notification per occurrence and reminder day, the day after included.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| reminders | enums | yes | BR-PLN-006 | on the due date | BR-PLN-006 |
| reminderTime | time | no | BR-PLN-006 | the time of the type | BR-PLN-006, BR-NOT-005 |

**Acceptance criteria**

- **AC-PLN-006-01 — Three days before (BR-PLN-006)**
  Given "Rent" due 2026-04-01 with reminder 3 days before
  When 2026-03-29 09:00 arrives
  Then the user is notified once
- **AC-PLN-006-02 — No reminder for confirmed (BR-PLN-006)**
  Given that occurrence confirmed on 2026-03-28
  When 2026-03-29 09:00 arrives
  Then no notification is sent
- **AC-PLN-006-03 — Reminder at the chosen time (BR-NOT-005)**
  Given the occurrence of AC-PLN-006-01 and the planned-payment reminder time set to 07:00
  When 2026-03-29 07:00 arrives
  Then the user is notified once, and nothing is sent before 07:00 nor again later that day
- **AC-PLN-006-04 — Paid from the reminder (BR-NOT-009)**
  Given the reminder of an occurrence of the user alone
  When the user chooses to pay it on the notification
  Then the app opens on the confirmation of that occurrence, and it stays pending until they confirm
- **AC-PLN-006-05 — Skipped from the reminder (BR-NOT-009)**
  Given that reminder
  When the user chooses to skip it on the notification
  Then the app asks first and skips it only when confirmed; if it was answered meanwhile, the user is told and nothing changes
- **AC-PLN-006-06 — A moment that had passed when it was set (BR-PLN-006)**
  Given it is 10:30 on 2026-04-01
  When the user creates "Rent" due that day, reminded on the due date at 10:15
  Then nothing is sent for it that day; and when they change the time to 10:45 at 10:35, the reminder comes at 10:45
- **AC-PLN-006-07 — A time of its own (BR-PLN-006)**
  Given "Rent" due 2026-04-01, reminded on the due date and 1 day before at 18:45, and the planned-payment reminder time at 09:00
  When 2026-03-31 and 2026-04-01 go by
  Then the user is notified once each day, at 18:45, and never at 09:00; and when its own time is taken away, the next one comes at 09:00
- **AC-PLN-006-08 — The next reminder is told before saving (BR-PLN-006)**
  Given it is 10:00 on 2026-04-01
  When the user sets "Rent" due 2026-04-02 with the reminder 1 day before at 09:00, and then adds the one on the due date
  Then they are told that no reminder is left to come, and then that the next one comes tomorrow at 09:00
- **AC-PLN-006-09 — The day after (BR-PLN-006)**
  Given "Rent" due 2026-04-01, reminded 3 days before at 18:45 and still pending
  When 2026-04-02 18:45 arrives
  Then the user is asked once whether they paid it, with the answers of BR-NOT-009, and nothing more is sent for it afterwards
- **AC-PLN-006-10 — No day after (BR-PLN-006)**
  Given on 2026-04-01 a payment without reminders, another one confirmed that day and a shared fixed expense, all due that day
  When 2026-04-02 goes by
  Then nothing is sent for any of them that day

**Edge cases**
- Reminder "none": nothing is sent, the day after included.
- Set on the due date after its reminders had passed: only the one of the day after comes.
- A reminder whose moment has already passed when the reminders or their time are set sends nothing for that occurrence (DEC-074, DEC-311). Changing anything else of the planned payment does not count as setting them.
- A time that the clocks of the user's zone skip on the day they change comes as much later as they skip.
- A shared fixed expense has no time of its own: each member gets their share at the time of their own type (DEC-145).

**Assumptions**
- The 09:00 default comes from DEC-085.

**Traceability:** FR-PLN-006 · BR-PLN-006, BR-NOT-005, BR-NOT-006, BR-NOT-009, BR-NOT-010, BR-NOT-011 · DEC-085, DEC-086, DEC-266, DEC-311, DEC-312, DEC-314, DEC-318 · SRC L240

### FR-PLN-007 — Recurrence

**Description:** Daily, weekly, monthly or yearly repetition with an end condition.

**Actor:** user · **Trigger:** setting a recurring planned payment

**Preconditions**
- Frequency is recurring.

**Main flow**
1. The user picks the unit and N (1–99), and weekdays (weekly) or the monthly mode.
2. The user picks the end: never, until a date, after N occurrences.
3. The system validates (BR-PLN-004, BR-PLN-005) and generates occurrences.

**Alternative and error flows**
- **A1 — Weekly without weekdays** (BR-PLN-004): rejected.

**Postconditions**
- Occurrences follow the rule.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| recurrence | structure | yes | section 2 | — | BR-PLN-004, BR-PLN-005 |

**Acceptance criteria**

- **AC-PLN-007-01 — Every 3 days (BR-PLN-004)**
  Given daily every 3 days from 2026-03-10
  When occurrences are generated
  Then they start 2026-03-10, 2026-03-13, 2026-03-16
- **AC-PLN-007-02 — Fourth Friday (BR-PLN-004)**
  Given monthly every 1 month on the fourth Friday from 2026-03-27
  When occurrences are generated
  Then they start 2026-03-27, 2026-04-24, 2026-05-22
- **AC-PLN-007-03 — N bounds (BR-PLN-004)**
  Given a recurrence
  When N is 100
  Then it is rejected; 99 is accepted
- **AC-PLN-007-04 — Until a date (BR-PLN-005)**
  Given monthly on day 5 from 2026-04-05 until 2026-06-30
  When occurrences are generated
  Then they are 2026-04-05, 2026-05-05 and 2026-06-05
- **AC-PLN-007-05 — Every 2 years (BR-PLN-004)**
  Given yearly every 2 years from 2026-07-01
  When occurrences are generated
  Then they start 2026-07-01, 2028-07-01

**Edge cases**
- Yearly on February 29 → February 28 in the years without it (DEC-257).

**Traceability:** FR-PLN-007 · BR-PLN-004, BR-PLN-005 · SRC L241-257

### FR-PLN-008 — Skip an occurrence

**Description:** An occurrence that did not happen can be skipped.

**Actor:** user · **Trigger:** skipping

**Preconditions**
- The occurrence is pending.

**Main flow**
1. The user asks to skip; the system asks to confirm.
2. The occurrence becomes skipped; no transaction is created; it counts toward "after N occurrences" (BR-PLN-012).

**Alternative and error flows**
- None.

**Postconditions**
- It no longer appears as pending.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| occurrence | reference | yes | pending | — | BR-PLN-012 |

**Acceptance criteria**

- **AC-PLN-008-01 — Skip (BR-PLN-012)**
  Given "Water bill" pending for March
  When the user skips it and confirms
  Then no transaction is created and March is no longer pending
- **AC-PLN-008-02 — Counts toward the end (BR-PLN-012)**
  Given a planned payment ending after 3 occurrences, with the first confirmed and the second skipped
  When occurrences are listed
  Then only one more occurrence remains
- **AC-PLN-008-03 — A shared one needs a connection (BR-PLN-012, BR-PLN-017)**
  Given Ana owns the shared fixed expense "Rent" and has no connection
  When Ana skips April
  Then it is refused, April is still pending and nothing waits to be uploaded

**Edge cases**
- Skipping an installment: the plan completes when its last installment is confirmed or skipped; skipped installments are not re-planned.

**Assumptions**
- Counting skipped occurrences toward the end is a team proposal.

**Traceability:** FR-PLN-008 · BR-PLN-012 · DEC-050, DEC-220

### FR-PLN-009 — Shared fixed expense

**Actor:** owner of a joint account · **Trigger:** creating a shared fixed expense

**Main flow**
1. The owner sets amount, recurrence and split (equal or amount per person); it takes effect when saved (BR-PLN-016).
2. Each occurrence gives each member their share (FR-PLN-010), and any member records the payment of the expense from the joint account.

**Acceptance criteria**

- **AC-PLN-009-01 — Equal split (BR-PLN-015)**
  Given the joint account "House" of Ana, Luis and Marta
  When Ana creates "Rent" of 1,500,000.00 monthly in equal parts
  Then each member has a planned transfer of 500,000.00 into "House"
- **AC-PLN-009-02 — Amount per person must add up (BR-PLN-015)**
  Given "Rent" of 1,500,000.00
  When Ana sets 700,000.00, 500,000.00 and 200,000.00
  Then it is refused; 800,000.00, 500,000.00 and 200,000.00 is accepted
- **Withdrawn: AC-PLN-009-03** — Nothing before approval (DEC-117: plans are not approved)
- **AC-PLN-009-04 — Changes by the owner apply forward (BR-PLN-017)**
  Given "Rent" and Luis's March share already confirmed
  When Ana changes the amount to 1,800,000.00
  Then Luis's March payment stays and April's shares are 600,000.00
- **AC-PLN-009-05 — A member leaves (BR-PLN-017)**
  Given "Rent" of 1,500,000.00 in equal parts among three
  When Marta leaves "House"
  Then from the next occurrence Ana's and Luis's shares are 750,000.00
- **AC-PLN-009-06 — Remainder by seniority (BR-PLN-015)**
  Given "Internet" of 100.00 in equal parts among Ana (owner), Luis (joined 1 March) and Marta (joined 5 March)
  When the shares are calculated
  Then Ana's is 33.34, Luis's 33.33 and Marta's 33.33
- **AC-PLN-009-07 — Any member pays the expense (BR-PLN-016)**
  Given April's "Rent" and "House" with 1,500,000.00
  When Marta records the payment of 1,500,000.00 from "House"
  Then it is recorded with author Marta, without approval, and the activity of "House" shows the payment
- **AC-PLN-009-08 — Only the owner changes it (BR-PLN-017)**
  Given "Rent" owned by Ana
  When Luis looks for changing its amount
  Then it is not offered
- **AC-PLN-009-09 — Category of the payment (BR-PLN-016)**
  Given "Rent" with Ana's category "Housing"
  When Luis records April's payment choosing his category "Home"
  Then the expense has Luis's "Home", and in May "Home" is proposed to him again
- **AC-PLN-009-10 — One payment closes it (BR-PLN-016)**
  Given April's "Rent" with reminders for Ana, Luis and Marta
  When Marta records the payment
  Then the occurrence is paid for everyone, no other reminder of it is sent, and the activity of "House" shows the payment
- **AC-PLN-009-11 — In the account's currency, with notice (BR-PLN-015, BR-PLN-017)**
  Given "House" in COP of Ana, Luis and Marta
  When Ana creates "Rent" in USD
  Then it is refused; in COP it is created and Luis and Marta are told, and they are told again when she deletes it
- **AC-PLN-009-12 — Passes to the new owner (BR-PLN-017)**
  Given "Rent" of Ana with her default category "Housing", Luis the longest-standing member
  When Ana leaves "House"
  Then "Rent" is Luis's with his default category "Housing", its pending occurrences stay, Marta is told and Ana no longer sees it; had Luis paid it before with "Home", it would have "Home"
- **AC-PLN-009-13 — A category of the former owner's own (BR-PLN-016, BR-PLN-017)**
  Given "Rent" of Ana with her own category "Flat"
  When Ana leaves "House" and Luis has never paid it
  Then "Rent" is Luis's without a category, he is asked to choose one, and recording April's payment asks him for one

**Traceability:** FR-PLN-009 · BR-PLN-015 to BR-PLN-017, BR-ACC-019 · DEC-114, DEC-117, DEC-125, DEC-126, DEC-146, DEC-148

### FR-PLN-010 — Pay one's share of a shared fixed expense

**Actor:** member · **Trigger:** confirming their share

**Preconditions**
- Connectivity (it is a transfer into a joint account, BR-ACC-020).

**Main flow**
1. The member confirms the planned transfer from one of their accounts; reminders go only to them.

**Acceptance criteria**

- **AC-PLN-010-01 — Confirm the share (BR-PLN-015)**
  Given Luis's share of 500,000.00 of "Rent"
  When he confirms it from "Bank"
  Then "Bank" lost 500,000.00 and "House" gained 500,000.00 with author Luis
- **AC-PLN-010-02 — Reminders only to the member (BR-ACC-022)**
  Given Luis's share due on 1 April with a reminder
  When the reminder goes out
  Then only Luis gets it
- **AC-PLN-010-03 — The member chooses the source account (BR-PLN-015)**
  Given Luis's new share of "Rent"
  When he accepts it choosing "Bank", and later changes it to "Savings"
  Then his planned transfer of 500,000.00 comes from "Savings" into "House"
- **AC-PLN-010-04 — Confirmed online, once (BR-PLN-015)**
  Given Luis's share due on 1 April
  When he confirms it and the answer is lost and sent again
  Then one transfer is recorded; without a connection nothing is recorded
- **AC-PLN-010-05 — Accepted online (BR-PLN-015)**
  Given Luis's new share of "Rent" and no connection
  When he accepts it choosing "Bank", or later changes it to "Savings"
  Then nothing is saved or queued and he is told a connection is needed; with a connection, sent twice with the same key, it is saved once

**Traceability:** FR-PLN-010 · BR-PLN-015, BR-ACC-020, BR-ACC-022, BR-XCT-009 · DEC-114, DEC-140, DEC-147

### FR-PLN-011 — Who paid

**Actor:** member · **Trigger:** looking at a shared fixed expense

**Acceptance criteria**

- **AC-PLN-011-01 — Paid and pending (BR-PLN-015)**
  Given April's "Rent" with Ana's and Luis's shares confirmed and Marta's pending
  When any member looks at April
  Then Ana and Luis show as paid and Marta as pending

**Traceability:** FR-PLN-011 · BR-PLN-015 · DEC-114

### FR-PLN-012 — Choose the account at confirmation

**Actor:** user · **Trigger:** confirming a pending occurrence

**Main flow**
1. The system proposes the planned account with its balance; the user may choose another one that accepts it and, when it offers several, the payment method (BR-PLN-018).
2. The rest is FR-PLN-005.

**Acceptance criteria**

- **AC-PLN-012-01 — Paid from another account (BR-PLN-018)**
  Given "Electricity" planned at 400,000.00 every month from "Checking" with 10,000.00, and "Savings" with 900,000.00
  When the user confirms March from "Savings" in cash
  Then "Savings" has 500,000.00, "Checking" has 10,000.00, the expense is the latest of "Savings" and April is still planned from "Checking"
- **AC-PLN-012-02 — From an account in another currency (BR-PLN-018, BR-PLN-010)**
  Given the "Electricity" of AC-PLN-012-01, "Dollars" with 1,000.00 USD and a rate of 4,000 COP per USD
  When the user confirms April from "Dollars"
  Then "Dollars" has 900.00 USD and the expense keeps 400,000.00 COP; without the converted amount it is rejected

**Traceability:** FR-PLN-012 · BR-PLN-018, BR-PLN-010, BR-TRX-009 · DEC-261

### FR-PLN-013 — Planned transfer

**Actor:** user · **Trigger:** planning a transfer

**Acceptance criteria**

- **AC-PLN-013-01 — Every month to savings (BR-PLN-019)**
  Given "Savings" planned at 200,000.00 every month from "Checking" with 1,000,000.00 to "Savings account" with 0.00
  When the user confirms March
  Then a transfer of 200,000.00 without category is recorded, "Checking" has 800,000.00 and "Savings account" 200,000.00; deleting it while it is the latest of both gives the money back and March is pending again
- **AC-PLN-013-02 — What it cannot be (BR-PLN-019)**
  Given a credit card "Visa" and "Checking" in COP
  When the user plans a transfer from "Visa", from "Checking" to itself, from "Checking" in USD, without a destination or with a category
  Then none is saved; from "Checking" to "Visa" it is
- **AC-PLN-013-03 — To an account in another currency (BR-PLN-019, FR-CUR-005)**
  Given a transfer of 200,000.00 COP planned from "Checking" to "Dollars" and a rate of 4,000 COP per USD
  When the user confirms it
  Then 50.00 USD is shown before confirming and arrives at "Dollars"; without it, it is rejected

**Traceability:** FR-PLN-013 · BR-PLN-019, BR-PLN-018, BR-ACC-009 · DEC-262
