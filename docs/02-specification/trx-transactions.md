# TRX — Transactions: specification

> Detailed specification of the transactions domain.
> Requirements: `../01-elicitation/domains/trx-transactions.md`.

## 1. Overview

Transactions are the only way balances change after an account is created. This domain records income,
expenses and transfers with their details, keeps them in a strict order per account, and enforces the
latest-transaction rule that protects balances: only a transaction that is the latest of every account
it affects can be fully edited or deleted; older ones only accept a new note, category or tags.

It also offers the history with search and filters, and starts installment plans for credit card
purchases and cash advances.

Depends on: ACC (balance rules, installment engine), CUR (conversion), CAT, TAG, CPT (details), PLN
(confirmed occurrences), XCT (amount entry, confirmation, search, offline upload). Feeds: HOM, STA, BUD,
DBT, WAR.

Monetary amounts in examples use "1,234.56" notation.

## 2. Entities

### Transaction

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| type | Kind of transaction | enum | yes | income, expense, transfer | — | user |
| amount | Amount in the (source) account's currency | money | yes | > 0, ≤ 999,999,999.99, two decimals (BR-TRX-001) | — | user; computed when it was typed in another currency (BR-TRX-027) |
| originalAmount | Amount typed, when its currency is not the account's | money | with originalCurrency | income, expense and debt transactions; BR-TRX-001 | none | user |
| originalCurrency | Currency of originalAmount | currency code | with originalAmount | one of the user's, ≠ the account's (BR-TRX-027) | none | user |
| account | Account of an income or expense | reference | income, expense | type allowed by BR-TRX-003 | — | user |
| sourceAccount | Account money leaves (transfer) | reference | transfer | ≠ destinationAccount (BR-TRX-004) | — | user |
| destinationAccount | Account money enters (transfer) | reference | transfer | ≠ sourceAccount | — | user |
| destinationAmount | Amount credited when currencies differ | money | cross-currency transfer | > 0, ≤ 999,999,999.99 | amount × rate of the day | system |
| effectiveRate | destinationAmount ÷ amount | decimal | cross-currency transfer | — | — | system |
| category | Category or subcategory | reference | income, expense | type matches (BR-CAT-008); none for transfers (BR-TRX-024) | — | user |
| note | Free text | text | no | ≤ 500 characters (BR-XCT-004) | empty | user |
| tags | Tags | references | no | 0–3, distinct (BR-TRX-006) | none | user |
| counterparty | Payer (income) or payee (expense) | reference | no | — | none | user |
| paymentMethod | Payment method | enum | yes | BR-TRX-005, BR-TRX-026, BR-TRX-028 | the only one of the account, or its debit card for an expense | user / system |
| warrantyMonths | Warranty | integer | no | expense only; none or 1–120 (BR-WAR-001) | none | user |
| grossAmount | Gross amount of an income | money | no | income only; ≥ amount, ≤ 999,999,999.99 (BR-TRX-023) | none | user |
| installments | Number of installments | integer | card expense, cash advance | 1–60 (BR-TRX-022) | what the card remembers, or 1 | user |
| origin | Where it came from | enum | yes | manual, planned payment, installment, debt | manual | system |
| recordedAt | When it was recorded | datetime | yes | UTC; never set by the user (BR-TRX-007, BR-XCT-007) | — | system |
| occurredOn | Day it happened, if it was another one | date | no | 0–30 days before recording (BR-TRX-030) | none | user |
| receivedAt | When the server accepted it | datetime | yes once synced | UTC | — | server |
| sequence | Recording order per account | integer | yes | strictly increasing per account | — | system |
| localRate | Rate to local currency on the transaction date | decimal | when currency ≠ local | BR-CUR-002 | — | system |
| deleted | Soft-deleted | boolean | yes | BR-TRX-013 | false | system |
| deletedAt | When it was deleted | datetime | if deleted | UTC | — | system |
| syncState | Upload state | enum | yes | pending, synced, failed (XCT) | pending | system |

**Order of an account** (BR-TRX-009): non-deleted transactions affecting the account, sorted by
recordedAt, then sequence. A transfer appears in the order of both its accounts.

**Effect on balances:** income +amount on account; expense −amount on account; transfer −amount on
sourceAccount and +destinationAmount (or +amount when currencies match) on destinationAccount.

### History filter state

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| period | Period filter | enum + dates | yes | rolling preset, calendar period with offset, or custom range | none (all time) | user |
| accounts | Account filter | references | yes | all or a non-empty selection | all | user |
| kind | Kind filter | enum | yes | none, no transfers, from planned payments | none | user |
| query | Search words | text | no | ≤ 100 characters | empty | user |
| showRunningBalance | Option | boolean | yes | — | false | user |
| showPlannedPayments | Option | boolean | yes | — | false | user |
| origin | Where the history was opened from | enum | yes | navigation, account detail | navigation | system |

Kept in memory for the session only (BR-TRX-016).

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Pending: recorded on the device
    Pending --> Active: accepted by the server
    Pending --> Failed: rejected or retries exhausted
    Failed --> Pending: user edits and retries
    Failed --> [*]: user discards
    Active --> Deleted: deleted while latest of all its accounts
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| — | Pending | user confirms a new transaction | all validations pass on the device | balance updated on the device; queued for upload |
| Pending | Active | upload succeeds | server re-validation passes (BR-XCT-008) | balance authoritative; alerts evaluated |
| Pending | Failed | server rejects, or 5 retries fail (BR-XCT-006) | — | user notified (FR-XCT-007); later queue items wait (BR-XCT-005) |
| Failed | Pending | user edits and retries | validations pass | queue resumes |
| Failed | — | user discards | confirmation | device balance reverted; queue resumes |
| Active | Deleted | user deletes | latest of every affected account (BR-TRX-010) | balances reverted; previous transaction becomes latest |

When online, Pending → Active happens immediately and the user does not see the Pending state.

## 4. Domain invariants

- BR-TRX-001 — Every amount is in (0, 999,999,999.99] with two decimals.
- BR-TRX-008, BR-ACC-004 — No operation leaves an account below its bound.
- BR-TRX-009 — Each account has a total order of its transactions; recordedAt never changes after recording.
- BR-TRX-010 — Full edits and deletions only on a transaction that is the latest of every account it affects.
- BR-TRX-013 — Deleted transactions are kept but have no effect anywhere.
- BR-TRX-026 — Payment method "credit card" ⇔ expense on a credit card account.
- BR-TRX-028 — Payment method "debit card" ⇒ expense on a savings, checking or general account.
- BR-TRX-027 — originalAmount and originalCurrency are both present or both absent, and originalCurrency is never the account's.
- Each account's balance equals its initial balance plus the effects of its non-deleted transactions.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| TransactionRecorded | a transaction becomes Active | ACC (balance, alerts), STA, BUD, GOL, HOM, WAR |
| TransactionEdited | an edit is accepted | ACC, STA, BUD (recalculation, BR-TRX-014) |
| TransactionDeleted | a deletion is accepted | ACC, STA, BUD, DBT (reopen, FR-DBT-009), ACC plans (cancel) |
| InstallmentPurchaseRecorded | card expense or cash advance with installments > 1 | ACC (FR-ACC-014) |
| UploadFailed | Pending → Failed | NOT (unsynced transactions type) |

## 6. Permissions

Only the owner can see, record, edit or delete their transactions. Transactions of accounts shared with
a group (later release) are read-only for other members.

## 7. Functional requirements

### FR-TRX-001 — Record an income

**Description:** The user records money entering one account.

**Actor:** user · **Trigger:** starting a new transaction of type income

**Preconditions**
- The user has at least one account of a type allowed for income (BR-TRX-003).

**Main flow**
1. The user enters the amount (FR-TRX-004) in the account's currency or in another of theirs, chooses the account (FR-TRX-011), the category (FR-CAT-007) and the payment method (FR-TRX-008), and optionally note, tags, payer and gross amount.
2. When the amount is in another currency, the system computes what the account receives with the rate of the day and shows it with that rate (BR-TRX-027).
3. The system validates required data and bounds (BR-TRX-001, BR-TRX-002, BR-TRX-003).
4. The system asks to confirm (BR-XCT-010); the user confirms.
5. The system assigns recordedAt and sequence (BR-TRX-007) and adds the amount to the account.

**Alternative and error flows**
- **A1 — Missing data** (BR-TRX-002): the system rejects and indicates the missing fields.
- **A2 — Amount out of bounds** (BR-TRX-001): the amount is rejected.
- **A3 — Cancel** (BR-XCT-010): after confirming the cancellation nothing is saved.
- **A4 — No stored rate, or less than 0.01 in the account's currency** (BR-TRX-027): rejected, telling the user why.

**Postconditions**
- The income is the latest transaction of its account; the balance increased by the amount.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.99 | — | BR-TRX-001 |
| currency of the amount | currency code | yes | user's currencies; the account's with a gross amount | the account's | BR-TRX-027 |
| account | reference | yes | general, cash, checking, savings, bonus, insurance, investment, loan, mortgage | — | BR-TRX-003 |
| category | reference | yes | income category or subcategory | — | BR-TRX-002, BR-CAT-008 |
| paymentMethod | enum | yes | cash, bank transfer | — | BR-TRX-005 |
| note, tags, counterparty, grossAmount | — | no | see FR-TRX-005 to FR-TRX-012 | — | — |

**Acceptance criteria**

- **AC-TRX-001-01 — Record an income (BR-TRX-002)**
  Given "Checking" with balance 500,000.00 COP
  When the user records an income of 2,000,000.00 to "Checking", category "Salary, invoices", payment method bank transfer, and confirms
  Then "Checking" has 2,500,000.00 and the income is its latest transaction
- **AC-TRX-001-02 — Category required (BR-TRX-002)**
  Given a user recording an income
  When they confirm without a category
  Then the income is not saved and the category is indicated as missing
- **AC-TRX-001-03 — Credit card not offered (BR-TRX-003)**
  Given accounts "Checking" and "Visa" (credit card)
  When the user chooses the account of an income
  Then "Checking" is offered and "Visa" is not
- **AC-TRX-001-04 — Amount bounds (BR-TRX-001)**
  Given a user recording an income
  When the amount is 0.00, or 1,000,000,000.00
  Then the amount is rejected; 0.01 and 999,999,999.99 are accepted
- **AC-TRX-001-05 — Timestamp assigned (BR-TRX-007)**
  Given the device time zone America/Bogota and the server clock at 2026-03-10T19:30:00Z
  When an income is recorded online
  Then it is stored with recordedAt 2026-03-10T19:30:00Z and shown as 2026-03-10 14:30
- **AC-TRX-001-06 — Cancel (BR-XCT-010)**
  Given a user who entered an income
  When they cancel and confirm the cancellation
  Then no transaction is recorded and balances are unchanged
- **AC-TRX-001-07 — Paid in another currency (BR-TRX-027)**
  Given "Checking" in COP with 0.00 and a rate of the day of 1 USD = 4,100.00 COP
  When the user records an income of 100.00 USD to "Checking"
  Then 410,000.00 COP is shown before confirming, "Checking" has 410,000.00 and the income keeps 100.00 USD

**Edge cases**
- Income into a loan or mortgage reduces its debt (balance rises toward 0); it is still an income in statistics. Paying a loan should be a transfer instead; this is not enforced.
- Hidden categories are not offered (BR-CAT-006).

**Traceability:** FR-TRX-001 · BR-TRX-001, BR-TRX-002, BR-TRX-003, BR-TRX-007, BR-TRX-027, BR-XCT-010 · DEC-007, DEC-010, DEC-011, DEC-030, DEC-227 · SRC L95-119

### FR-TRX-002 — Record an expense

**Description:** The user records money leaving one account, subject to the account's bound.

**Actor:** user · **Trigger:** starting a new transaction of type expense

**Preconditions**
- The user has at least one account of a type allowed for expenses.

**Main flow**
1. The user enters amount, in the account's currency or in another of theirs, account, category and payment method, and optional details (note, tags, payee, warranty; installments on credit cards, FR-TRX-028). An amount in another currency is computed and shown as in FR-TRX-001 (BR-TRX-027).
2. The system validates (BR-TRX-001, BR-TRX-002, BR-TRX-003) and checks the account's bound after the expense, in the account's currency (BR-TRX-008, BR-ACC-004, BR-ACC-005).
3. The system asks to confirm; the user confirms.
4. The system assigns recordedAt and sequence (BR-TRX-007) and subtracts the amount.

**Alternative and error flows**
- **A1 — Insufficient balance** (BR-ACC-004, BR-ACC-005): the system rejects, showing the account's available balance (or available credit).
- **A2 — Missing data** (BR-TRX-002), **A3 — Amount out of bounds** (BR-TRX-001), **A4 — Cancel** (BR-XCT-010), **A5 — No stored rate** (BR-TRX-027): as in FR-TRX-001.

**Postconditions**
- The expense is the latest transaction of its account.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.99; balance bound | — | BR-TRX-001, BR-ACC-004 |
| currency of the amount | currency code | yes | user's currencies | the account's | BR-TRX-027 |
| account | reference | yes | general, cash, checking, credit card, savings, bonus, insurance, investment, loan, mortgage | the last one used | BR-TRX-003, BR-TRX-029 |
| category | reference | yes | expense category or subcategory | — | BR-TRX-002 |
| paymentMethod | enum | yes | the ones of the account (FR-TRX-008) | its debit card, when it has one | BR-TRX-005, BR-TRX-026, BR-TRX-028 |

**Acceptance criteria**

- **AC-TRX-002-01 — Record an expense (BR-TRX-002)**
  Given "Wallet" (cash) with 80,000.00
  When the user records an expense of 25,000.00 from "Wallet", category "Restaurant, fast food", payment method cash, and confirms
  Then "Wallet" has 55,000.00
- **AC-TRX-002-02 — Exactly the whole balance (BR-ACC-004)**
  Given "Wallet" with 55,000.00
  When an expense of 55,000.00 is recorded
  Then it is accepted and "Wallet" has 0.00
- **AC-TRX-002-03 — One cent too much (BR-ACC-004, BR-TRX-008)**
  Given "Wallet" with 55,000.00
  When an expense of 55,000.01 is attempted
  Then it is rejected and the available 55,000.00 is shown
- **AC-TRX-002-04 — Checked per account, not overall (BR-ACC-005)**
  Given "Wallet" with 10,000.00 and "Savings" with 5,000,000.00
  When an expense of 20,000.00 from "Wallet" is attempted
  Then it is rejected
- **AC-TRX-002-05 — Credit card within its limit (BR-ACC-004)**
  Given "Visa" with credit limit 2,000,000.00 and balance −1,900,000.00
  When an expense of 100,000.00 is recorded on "Visa"
  Then it is accepted with balance −2,000,000.00, and a further expense of 0.01 is rejected
- **AC-TRX-002-06 — Loan without lower bound (BR-ACC-004)**
  Given a loan account with balance −10,000,000.00
  When an expense of 500,000.00 is recorded on it
  Then it is accepted with balance −10,500,000.00
- **AC-TRX-002-07 — Expense category required (BR-TRX-002, BR-TRX-003)**
  Given a user recording an expense
  When they look for "Salary, invoices"
  Then it is not offered, because it is an income category
- **AC-TRX-002-08 — Amount bounds (BR-TRX-001)**
  Given a user recording an expense
  When the amount is 1,000,000,000.00
  Then it is rejected
- **AC-TRX-002-09 — Timestamp assigned (BR-TRX-007)**
  Given a user recording an expense
  When they look for a date field
  Then there is none; the date and time shown after saving are the moment it was recorded
- **AC-TRX-002-10 — Cancel (BR-XCT-010)**
  Given a user who entered an expense
  When they cancel and confirm the cancellation
  Then nothing is recorded
- **AC-TRX-002-11 — Local currency from an account in another (BR-TRX-027, BR-CUR-002)**
  Given local currency COP, "Dollars" with 100.00 USD and a rate of the day of 1 USD = 4,100.00 COP
  When the user records an expense of 13,000.00 COP from "Dollars"
  Then "Dollars" has 96.83 USD, the expense is 3.17 USD and keeps 13,000.00 COP, and it counts as 13,000.00 COP in every total
- **AC-TRX-002-12 — Bound checked in the account's currency (BR-TRX-027, BR-ACC-004)**
  Given "Dollars" with 10.00 USD and a rate of the day of 1 USD = 4,100.00 COP
  When an expense of 50,000.00 COP (12.20 USD) from "Dollars" is attempted
  Then it is rejected and the available 10.00 USD is shown
- **AC-TRX-002-13 — Usual account (BR-TRX-029)**
  Given a last expense from "Savings" paid by bank transfer
  When the user starts a new expense
  Then it already has "Savings" and bank transfer, and only the amount and the category are missing; started from "Wallet", it keeps "Wallet"

**Edge cases**
- Offline expense accepted on the device but rejected later because another device spent the money first → Failed (BR-XCT-008).
- Expense in a credit card account sets the payment method to credit card (BR-TRX-026; FR-TRX-008).

**Traceability:** FR-TRX-002 · BR-TRX-001, BR-TRX-002, BR-TRX-003, BR-TRX-007, BR-TRX-008, BR-TRX-027, BR-ACC-004, BR-ACC-005, BR-XCT-010 · DEC-001, DEC-011, DEC-030, DEC-227 · SRC L95-119, L128-130

### FR-TRX-003 — Record a transfer

**Description:** The user moves money between two of their accounts, possibly in different currencies.

**Actor:** user · **Trigger:** starting a new transaction of type transfer

**Preconditions**
- The user has at least two accounts.

**Main flow**
1. The user enters amount, source and destination accounts and payment method, and optionally note and tags.
2. If currencies differ, the system computes the destination amount with the rate of the day and shows it with that rate (FR-CUR-005).
3. The system validates (BR-TRX-001, BR-TRX-002, BR-TRX-004) and checks the source account's bound (BR-TRX-008, BR-ACC-004, BR-ACC-005).
4. The system asks to confirm; the user confirms.
5. The system records the transfer once, with one recordedAt (BR-TRX-007) and a sequence in each account; it debits the source and credits the destination in one operation.

**Alternative and error flows**
- **A1 — Same account** (BR-TRX-004): rejected.
- **A2 — Insufficient balance** (BR-ACC-004): rejected, showing the source's available balance.
- **A3 — Cancel** (BR-XCT-010): nothing is saved.

**Postconditions**
- The transfer is the latest transaction of both accounts. It has no category (BR-TRX-024) and is never income or expense (BR-STA-002).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.99; source bound | — | BR-TRX-001, BR-ACC-004 |
| sourceAccount | reference | yes | any type | — | BR-TRX-003 |
| destinationAccount | reference | yes | any type, ≠ source | — | BR-TRX-004 |
| destinationAmount | money | computed when currencies differ | 0.01–999,999,999.99 | amount × rate | FR-CUR-005 |
| paymentMethod | enum | yes | cash, bank transfer | — | BR-TRX-005 |

**Acceptance criteria**

- **AC-TRX-003-01 — Transfer between same-currency accounts (BR-TRX-002)**
  Given "Checking" 1,000,000.00 COP and "Savings" 0.00 COP
  When the user transfers 300,000.00 from "Checking" to "Savings" by bank transfer and confirms
  Then "Checking" has 700,000.00, "Savings" has 300,000.00, and the transfer is the latest of both
- **AC-TRX-003-02 — Same account rejected (BR-TRX-004)**
  Given a user recording a transfer
  When source and destination are both "Checking"
  Then the transfer is not saved
- **AC-TRX-003-03 — Insufficient source balance (BR-TRX-008, BR-ACC-004, BR-ACC-005)**
  Given "Checking" 100,000.00 and "Savings" 9,000,000.00
  When the user transfers 100,000.01 from "Checking" to "Savings"
  Then it is rejected
- **AC-TRX-003-04 — Between currencies (FR-CUR-005)**
  Given "Dollars" 500.00 USD, "Checking" in COP and a rate of the day of 4,000.00
  When the user transfers 100.00 USD from "Dollars" to "Checking"
  Then 400,000.00 COP is shown before confirming, "Dollars" decreases by 100.00, "Checking" increases by 400,000.00 and the effective rate stored is 4,000.00
- **AC-TRX-003-05 — Paying a credit card (BR-TRX-003)**
  Given "Checking" 1,000,000.00 and "Visa" −600,000.00
  When the user transfers 600,000.00 from "Checking" to "Visa"
  Then "Visa" has 0.00 and the transfer counts neither as income nor as expense
- **AC-TRX-003-06 — No category (BR-TRX-024)**
  Given a user recording a transfer
  When they fill the transfer
  Then no category is asked
- **AC-TRX-003-07 — Amount bounds (BR-TRX-001)**
  Given a user recording a transfer
  When the amount is 0.00
  Then it is rejected
- **AC-TRX-003-08 — One timestamp for both accounts (BR-TRX-007)**
  Given a transfer recorded at 2026-03-10T15:00:00Z
  When the histories of both accounts are viewed
  Then both show the same date and time
- **AC-TRX-003-09 — Cancel (BR-XCT-010)**
  Given a user who entered a transfer
  When they cancel and confirm
  Then no balance changes

**Edge cases**
- Destination amount above 999,999,999.99 after conversion → rejected (BR-TRX-001 applies to it).
- Transfer from a credit card is a cash advance (FR-TRX-029).
- Transfer into a credit card above its debt would make its balance positive: allowed (no upper bound).

**Traceability:** FR-TRX-003 · BR-TRX-001, BR-TRX-002, BR-TRX-004, BR-TRX-007, BR-TRX-008, BR-TRX-024, BR-ACC-004, BR-ACC-005, BR-XCT-010 · DEC-005, DEC-030 · SRC L99, L109

### FR-TRX-004 — Enter the amount with arithmetic

**Description:** The amount can be typed as an expression evaluated by FR-XCT-001.

**Actor:** user · **Trigger:** entering the amount

**Preconditions**
- None.

**Main flow**
1. The user types an expression.
2. The system evaluates it (BR-XCT-001) and uses the result as amount, subject to BR-TRX-001.

**Alternative and error flows**
- **A1 — Invalid result** (BR-XCT-001, BR-TRX-001): rejected, previous value kept.

**Postconditions**
- The amount holds the result with two decimals.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| expression | text | yes | digits, separators, + − × ÷ ( ) | — | BR-XCT-001 |

**Acceptance criteria**

- **AC-TRX-004-01 — Expression evaluated (BR-TRX-001)**
  Given a user entering an expense amount
  When they type (12,500 + 7,500) × 3
  Then the amount is 60,000.00
- **AC-TRX-004-02 — Result above the maximum (BR-TRX-001)**
  Given a user entering an amount
  When they type 999,999,999 + 1
  Then the result is rejected and the previous value is kept

**Edge cases**
- See FR-XCT-001 for division by zero and malformed expressions.

**Traceability:** FR-TRX-004 · BR-TRX-001, BR-XCT-001 · DEC-007 · SRC L101, L111

### FR-TRX-005 — Note

**Description:** An optional note describes the transaction.

**Actor:** user · **Trigger:** adding details

**Preconditions**
- None.

**Main flow**
1. The user types a note; the system trims it and stores it (BR-XCT-004).

**Alternative and error flows**
- **A1 — Too long** (BR-XCT-004): characters beyond 500 cannot be entered.

**Postconditions**
- The note appears in the history and is searchable (BR-TRX-018).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| note | text | no | ≤ 500 characters, spaces counted | empty | BR-XCT-004 |

**Acceptance criteria**

- **AC-TRX-005-01 — Note limit (BR-XCT-004)**
  Given a user adding a note
  When they type 500 characters including spaces
  Then the note is accepted, and a 501st character cannot be entered
- **AC-TRX-005-02 — Trimmed (BR-XCT-004)**
  Given a user adding the note "  lunch  "
  When the transaction is saved
  Then the note is "lunch"

**Edge cases**
- A note made only of spaces is stored as empty.

**Traceability:** FR-TRX-005 · BR-XCT-004 · DEC-023, DEC-034 · SRC L113

### FR-TRX-006 — Tags

**Description:** Up to three distinct tags can be attached.

**Actor:** user · **Trigger:** adding details

**Preconditions**
- None (tags can be created on the way, FR-TAG-001).

**Main flow**
1. The user picks tags from the list (searchable, FR-TAG-002) or creates one.
2. The system attaches them (BR-TRX-006); removing one asks for confirmation.

**Alternative and error flows**
- **A1 — Fourth tag** (BR-TRX-006): adding is not possible until one is removed.

**Postconditions**
- Tags appear in the history and count in tag statistics and budgets.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| tags | references | no | 0–3 distinct | none | BR-TRX-006 |

**Acceptance criteria**

- **AC-TRX-006-01 — Three tags maximum (BR-TRX-006)**
  Given a transaction with tags "Trip", "Family" and "Car"
  When the user tries to add "Work"
  Then it cannot be added until one tag is removed
- **AC-TRX-006-02 — No duplicates (BR-TRX-006)**
  Given a transaction with tag "Trip"
  When the user picks "Trip" again
  Then the transaction still has one "Trip"
- **AC-TRX-006-03 — Removing asks to confirm (BR-XCT-010)**
  Given a transaction with tag "Trip"
  When the user removes "Trip" and does not confirm
  Then "Trip" remains

**Edge cases**
- A tag deleted later cannot happen while in use (BR-TAG-002).

**Traceability:** FR-TRX-006 · BR-TRX-006 · SRC L114

### FR-TRX-007 — Payer or payee

**Description:** An income can name its payer and an expense its payee, from the counterparty registry.

**Actor:** user · **Trigger:** adding details

**Preconditions**
- None (counterparties can be registered on the way, FR-CPT-001).

**Main flow**
1. The user picks a counterparty or registers a new one.
2. The system stores it as payer (income) or payee (expense).

**Alternative and error flows**
- None.

**Postconditions**
- The counterparty is searchable in the history.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| counterparty | reference | no | existing counterparty | none | BR-CPT-002 |

**Acceptance criteria**

- **AC-TRX-007-01 — Payee on an expense**
  Given a counterparty "Ana Pérez"
  When the user records an expense with payee "Ana Pérez"
  Then searching the history for "Ana" lists that expense
- **AC-TRX-007-02 — No counterparty on transfers**
  Given a user recording a transfer
  When they fill the details
  Then no payer or payee is asked

**Edge cases**
- None.

**Assumptions**
- Transfers have no counterparty: the source lists payer and payee only for income and expense.

**Traceability:** FR-TRX-007 · SRC L115

### FR-TRX-008 — Payment method

**Description:** Every transaction has a payment method from those its type and its account allow; on credit card accounts it is always "credit card", and an account with a debit card suggests it for its expenses.

**Actor:** user / system · **Trigger:** recording a transaction

**Preconditions**
- None.

**Main flow**
1. The system offers the methods allowed for the type and account (BR-TRX-005, BR-TRX-026, BR-TRX-028).
2. When there is only one, the system sets it and does not allow changing it.
3. On an expense of an account with a debit card, the system suggests the card.
4. When the account has more than one debit card, the user says which one paid.
5. The user picks a method in every other case, or another one than the suggested.

**Alternative and error flows**
- **A1 — No method** (BR-TRX-002): the transaction is not saved.
- **A2 — The account has no debit card registered** (BR-ACC-027): on an expense of a savings, checking or general account the user can register it without leaving what they are recording (FR-ACC-022).

**Postconditions**
- The method is stored.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| paymentMethod | enum | yes | income/transfer: cash, bank transfer; expense: cash, bank transfer, debit card, credit card, mobile payment, web payment; offered per account | the only one of the account, or its debit card for an expense | BR-TRX-005, BR-TRX-026, BR-TRX-028 |

**Acceptance criteria**

- **AC-TRX-008-01 — Methods follow the account (BR-TRX-005, DEC-178)**
  Given a user recording an income or an expense
  When the account is a cash account, a checking account without a debit card or, for an expense, a credit card
  Then the payment method is set to cash, bank transfer or credit card and cannot be changed; on any other account without a debit card only cash and bank transfer are offered
- **AC-TRX-008-02 — Methods for expense (BR-TRX-005, DEC-178)**
  Given a user recording an expense on a savings account without a debit card
  When they choose the payment method
  Then cash and bank transfer are offered, and credit card is not (BR-TRX-026)
- **AC-TRX-008-03 — Fixed on credit card accounts (BR-TRX-026)**
  Given a user recording an expense on "Visa" (credit card)
  When they reach the payment method
  Then it is set to credit card and cannot be changed
- **AC-TRX-008-04 — Promise of payment does not exist (BR-TRX-005)**
  Given a user recording any transaction
  When they choose the payment method
  Then "promise of payment" is not offered
- **AC-TRX-008-05 — The debit card of the account (BR-TRX-028)**
  Given the savings account "Bank", first without a debit card and then with "Visa debit"
  When the user records an expense on "Bank"
  Then without the card they can register it there, and with it "debit card" is offered and already chosen; the user can still pick cash or bank transfer, and an income or a transfer does not offer it
- **AC-TRX-008-06 — The method of what is edited (BR-TRX-005)**
  Given an expense of "Bank" paid by debit card, and "Bank" no longer with a card
  When the user edits the expense
  Then its method is still debit card and can stay; moving it to another account offers only the methods of that account
- **AC-TRX-008-07 — Which debit card (BR-TRX-028)**
  Given "Nequi" with the debit cards "Visa" and "Mastercard"
  When the user records an expense paid by debit card
  Then they must say which one; the next expense starts with that one, and with a single card nothing is asked
- **AC-TRX-008-08 — An account or a credit card (FR-TRX-008)**
  Given a cash account, a savings account and a credit card
  When the user records or plans an expense
  Then they choose first between an account and a credit card, and each list has only its own

**Edge cases**
- Changing the account of a draft expense from "Visa" to "Bank" clears the method the first one set, so the user picks again; a method the user picked stays while the new account offers it.

**Traceability:** FR-TRX-008 · BR-TRX-005, BR-TRX-026, BR-TRX-028 · DEC-042, DEC-049, DEC-178, DEC-235, DEC-280 · SRC L117

### FR-TRX-009 — Warranty period

**Description:** An expense can carry a warranty period in months.

**Actor:** user · **Trigger:** adding details to an expense

**Preconditions**
- The transaction is an expense.

**Main flow**
1. The user picks "none" or a number of months (BR-WAR-001).
2. The system stores it; the warranty appears in the warranties list (FR-WAR-002).

**Alternative and error flows**
- **A1 — Out of range** (BR-WAR-001): rejected.

**Postconditions**
- Expiry is computed by BR-WAR-002.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| warrantyMonths | integer | no | none or 1–120 | none | BR-WAR-001 |

**Acceptance criteria**

- **AC-TRX-009-01 — Warranty on an expense (BR-WAR-001)**
  Given an expense recorded on 2026-03-10
  When the user sets a 12-month warranty
  Then the warranties list shows it expiring on 2027-03-10
- **AC-TRX-009-02 — Not offered on income (BR-WAR-001)**
  Given a user recording an income
  When they open the details
  Then no warranty is offered
- **AC-TRX-009-03 — Range (BR-WAR-001)**
  Given a user setting a warranty
  When they choose 121 months
  Then it is rejected; 120 is accepted

**Edge cases**
- Warranty can be added or changed only while the expense is the latest of its account (BR-TRX-011 lists only note, category, tags for older ones).

**Traceability:** FR-TRX-009 · BR-WAR-001 · DEC-056 · SRC L118

### FR-TRX-010 — Date and time set by the system

**Description:** The system timestamps every transaction; the user never sets or edits that timestamp. The user can say that it happened on an earlier day.

**Actor:** system · **Trigger:** recording a transaction

**Preconditions**
- None.

**Main flow**
1. Online: the system uses the server clock at recording.
2. Offline: the device uses its clock corrected by the last measured server offset (BR-XCT-007).
3. The timestamp is stored in UTC and never changes, even when the transaction is edited (BR-TRX-007).
4. If the user says the day it happened, the system keeps it beside the timestamp and uses it for the history, the statistics, the budgets, the rate, the installments and the warranty (BR-TRX-030).

**Alternative and error flows**
- **A1 — Implausible offline time** (BR-XCT-007): the upload fails and goes to failed-upload handling.
- **A2 — Day out of range** (BR-TRX-030): the transaction is not saved.

**Postconditions**
- recordedAt fixes the transaction's place in each account's order.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| occurredOn | date | no | from 30 days before recording to the day of recording | the day of recording | BR-TRX-030 |

**Acceptance criteria**

- **AC-TRX-010-01 — Edit keeps the timestamp (BR-TRX-007)**
  Given an expense recorded at 2026-03-10T15:00:00Z that is the latest of its account
  When the user edits its amount on 2026-03-11
  Then its recordedAt is still 2026-03-10T15:00:00Z
- **AC-TRX-010-02 — Offline time corrected (BR-TRX-007)**
  Given a device whose clock is 2 minutes ahead of the server, measured at its last contact
  When an expense is recorded offline at device time 10:02
  Then its recordedAt is 10:00 in the same time zone
- **AC-TRX-010-03 — Day range (BR-TRX-030)**
  Given a user recording an expense on 2026-12-19 in their time zone
  When they say it happened on 2026-11-19, 2026-11-18 or 2026-12-20
  Then the first is accepted and the other two are rejected; 2026-12-19 is the same as saying nothing
- **AC-TRX-010-04 — The last one recorded is still the latest (BR-TRX-030)**
  Given an account with an expense recorded today
  When the user records another that happened 5 days ago
  Then the second one is the latest of the account: it can be edited in every field and deleted, and the first cannot
- **AC-TRX-010-05 — Day out of range refused (BR-TRX-030)**
  Given an account with 1,000.00
  When the user records an expense that happens tomorrow or happened 31 days ago
  Then it is rejected and the balance is still 1,000.00
- **AC-TRX-010-06 — Its place in the history (BR-TRX-030, BR-TRX-017)**
  Given an account that held 100,000.00 and an expense of 30,000.00 today
  When the user records an expense of 10,000.00 that happened 3 days ago
  Then the history lists it below the other, with a running balance of 90,000.00, and today's shows 60,000.00

**Edge cases**
- Device time zone changes do not change stored times, only their display (BR-XCT-013).

**Traceability:** FR-TRX-010 · BR-TRX-007, BR-TRX-030, BR-XCT-007 · DEC-010, DEC-059, DEC-258 · SRC L116

### FR-TRX-011 — Choose the account

**Description:** Accounts are chosen from a searchable list restricted to the types the transaction type accepts.

**Actor:** user · **Trigger:** choosing the account(s)

**Preconditions**
- None.

**Main flow**
1. The system lists the user's accounts whose type is allowed (BR-TRX-003), with search (BR-XCT-012).
2. The user picks one (or, for a transfer, the source and then the destination).

**Alternative and error flows**
- **A1 — No allowed account**: the system offers to create one (FR-ACC-001).

**Postconditions**
- The chosen account determines the amount's currency until the user picks another (BR-TRX-027).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 characters | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-TRX-011-01 — Filter by type (BR-TRX-003)**
  Given accounts "Wallet" (cash), "Visa" (credit card) and "Mortgage" (mortgage)
  When the user chooses the account of an income
  Then "Wallet" and "Mortgage" are listed and "Visa" is not
- **AC-TRX-011-02 — Search (BR-XCT-012)**
  Given accounts "Bank savings" and "Wallet"
  When the user searches "bank"
  Then only "Bank savings" is listed

**Edge cases**
- Accounts created offline appear immediately.

**Traceability:** FR-TRX-011 · BR-TRX-003, BR-XCT-012 · DEC-011 · SRC L103, L109

### FR-TRX-012 — Gross amount of an income

**Description:** An income can also record its gross amount, used by the debt-to-income ratio.

**Actor:** user · **Trigger:** adding details to an income

**Preconditions**
- The transaction is an income.

**Main flow**
1. The user enters the gross amount.
2. The system validates it (BR-TRX-023); the account still receives the (net) amount.

**Alternative and error flows**
- **A1 — Gross lower than net** (BR-TRX-023): rejected.

**Postconditions**
- Statistics may use the gross amount (BR-STA-006).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| grossAmount | money | no | amount ≤ value ≤ 999,999,999.99 | none | BR-TRX-023 |

**Acceptance criteria**

- **AC-TRX-012-01 — Gross recorded, net credited (BR-TRX-023)**
  Given "Checking" with 0.00
  When the user records an income of 3,600,000.00 with gross amount 4,000,000.00
  Then "Checking" has 3,600,000.00 and the income keeps 4,000,000.00 as gross
- **AC-TRX-012-02 — Gross below net (BR-TRX-023)**
  Given an income of 3,600,000.00
  When the user enters a gross amount of 3,500,000.00
  Then it is rejected

**Edge cases**
- Gross equal to net is accepted.

**Traceability:** FR-TRX-012 · BR-TRX-023 · DEC-026

### FR-TRX-013 — Transaction history

**Description:** All transactions, newest first, loaded in pages as the user advances.

**Actor:** user · **Trigger:** opening the history

**Preconditions**
- None.

**Main flow**
1. The system lists non-deleted transactions in BR-TRX-025 order, applying the current filters (FR-TRX-017 to FR-TRX-023).
2. Each item shows category (or "Transfer"), account(s), note, amount, date and, if enabled, running balance. An amount typed in another currency shows both amounts (BR-TRX-027), a transfer between currencies shows what left and what arrived, and an amount in another currency than the local one shows its local value (FR-CUR-006).
3. As the user reaches the end of the loaded items, the system loads the next page.

**Alternative and error flows**
- **A1 — Empty**: the system states that there are no transactions for the filters.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| filters | filter state | yes | section 2 | defaults | BR-TRX-016 |

**Acceptance criteria**

- **AC-TRX-013-01 — Newest first (BR-TRX-025)**
  Given transactions recorded at 09:00, 12:00 and 18:00 on the same day
  When the history is opened
  Then they are listed 18:00, 12:00, 09:00
- **AC-TRX-013-02 — Same time ordered by recording (BR-TRX-025)**
  Given two transactions with the same recordedAt, recorded in the order A then B
  When the history is opened
  Then B is listed before A
- **AC-TRX-013-03 — Deleted not listed (BR-TRX-013)**
  Given a deleted expense
  When the history is opened
  Then it is not listed
- **AC-TRX-013-04 — Movements without category (BR-DBT-010)**
  Given a debt loan without category and an expense in "Groceries"
  When the user opens the history and searches "groceries"
  Then the loan is listed in the history without a category and the search lists only the expense
- **AC-TRX-013-05 — Amount typed in another currency (BR-TRX-027)**
  Given local currency COP, an expense of 10.00 USD recorded in "Checking" as 40,000.00 COP, and an expense of 25.00 USD in "Dollars" at 1 USD = 4,000.00 COP
  When the history is opened
  Then the first shows 40,000.00 COP and 10.00 USD, and the second 25.00 USD and its value of 100,000.00 COP
- **AC-TRX-013-06 — A transfer seen from one account (BR-TRX-017)**
  Given a transfer of 100.00 USD from "Dollars" that delivered 400,000.00 COP to "Checking"
  When the transactions of "Checking" are listed
  Then it shows as 400,000.00 COP that entered, with 100.00 USD beside it, and its running balance is in COP

**Edge cases**
- Pending (not yet uploaded) transactions are listed and marked as pending (FR-XCT-006).

**Assumptions**
- Page size is a technical choice (phase 4).

**Traceability:** FR-TRX-013 · BR-TRX-017, BR-TRX-025, BR-TRX-027 · DEC-227 · SRC L63-66, L194

### FR-TRX-014 — Search transactions

**Description:** Words typed by the user filter the history immediately.

**Actor:** user · **Trigger:** typing a query

**Preconditions**
- None.

**Main flow**
1. The user types; on each change the system lists the transactions in which every fragment of the query (BR-XCT-012) is found in some field of BR-TRX-018, combined with the active filters.
2. Results keep BR-TRX-025 order.

**Alternative and error flows**
- **A1 — No results**: the system says so.

**Postconditions**
- The query is part of the filter state (BR-TRX-016).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 characters | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-TRX-014-01 — Fragments across fields (BR-XCT-012)**
  Given an expense with note "taxi" and tag "Airport", an expense with note "taxi" and no tags, and one with note "coffee"
  When the user searches "air taxi"
  Then only the first expense is listed
- **AC-TRX-014-02 — History order kept (BR-XCT-012, BR-TRX-025)**
  Given an expense with note "taxi airport" recorded before one with note "taxi"
  When the user searches "taxi"
  Then both are listed, "taxi" first
- **AC-TRX-014-03 — Fields searched (BR-TRX-018)**
  Given an expense with no note, category "Groceries", account "Wallet", payee "Ana Pérez" and tag "Family"
  When the user searches "family", then "groceries", then "ana"
  Then the expense is listed each time
- **AC-TRX-014-04 — Search within filters (BR-TRX-018)**
  Given the history filtered to "Wallet"
  When the user searches "taxi"
  Then only "Wallet" transactions with "taxi" are listed

**Edge cases**
- Accents and case ignored ("cafe" finds "Café").
- Amount values are not searched.

**Traceability:** FR-TRX-014 · BR-TRX-018, BR-XCT-012 · DEC-024, DEC-092 · SRC L64, L450

### FR-TRX-015 — Show the running balance

**Description:** Optionally, each item shows its account's balance right after it.

**Actor:** user · **Trigger:** turning the option on

**Preconditions**
- None.

**Main flow**
1. The user turns the option on.
2. The system shows, for each transaction, the running balance (BR-TRX-017).

**Alternative and error flows**
- None.

**Postconditions**
- The option stays on for the session (BR-TRX-016).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| showRunningBalance | boolean | yes | — | false | BR-TRX-017 |

**Acceptance criteria**

- **AC-TRX-015-01 — Running balance (BR-TRX-017)**
  Given "Wallet" created with 100,000.00, then an expense of 30,000.00 and an income of 50,000.00
  When the option is on
  Then the expense shows 70,000.00 and the income 120,000.00
- **AC-TRX-015-02 — Transfer without account filter (BR-TRX-017)**
  Given "Checking" 500,000.00 transfers 200,000.00 to "Savings" 0.00
  When the option is on and no account filter applies
  Then the transfer shows 300,000.00, the balance of "Checking"
- **AC-TRX-015-03 — Transfer filtered by destination (BR-TRX-017)**
  Given the transfer of AC-TRX-015-02
  When the history is filtered to "Savings"
  Then the transfer shows 200,000.00

**Edge cases**
- Hide amounts masks running balances too (BR-SET-002).

**Assumptions**
- The account chosen for transfers (BR-TRX-017) is a team proposal.

**Traceability:** FR-TRX-015 · BR-TRX-017 · SRC L64, L66

### FR-TRX-016 — Show planned payments in the history

**Description:** Optionally, upcoming planned payment occurrences appear among the transactions.

**Actor:** user · **Trigger:** turning the option on

**Preconditions**
- None.

**Main flow**
1. The user turns the option on.
2. The system adds pending occurrences due within the period filter (or the next 30 days when no period is set), marked as planned and placed by due date.

**Alternative and error flows**
- None.

**Postconditions**
- Balances and running balances ignore planned occurrences.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| showPlannedPayments | boolean | yes | — | false | — |

**Acceptance criteria**

- **AC-TRX-016-01 — Planned occurrence shown apart**
  Given a pending planned expense "Rent" of 1,500,000.00 due in 5 days
  When the option is on
  Then "Rent" appears marked as planned and no balance changes
- **AC-TRX-016-02 — An installment with its own amount (BR-PLN-020)**
  Given a plan with pending installments of 124,000.00 and 123,000.00
  When the option is on
  Then each one appears with its own amount

**Edge cases**
- Skipped and confirmed occurrences are never shown as planned (confirmed ones appear as transactions).

**Assumptions**
- The 30-day window without a period filter is a team proposal.

**Traceability:** FR-TRX-016 · BR-PLN-020 · DEC-320 · SRC L64

### FR-TRX-017 — Rolling period filter

**Description:** The history can be limited to the last 7 days, 30 days, 12 weeks, 6 months or 1 year.

**Actor:** user · **Trigger:** choosing a preset

**Preconditions**
- None.

**Main flow**
1. The user picks a preset.
2. The system shows transactions recorded from (today − preset + 1 day) at 00:00 to now, in the device time zone.

**Alternative and error flows**
- None.

**Postconditions**
- The preset replaces any other period filter.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| preset | enum | yes | 7D, 30D, 12W, 6M, 1Y | — | — |

**Acceptance criteria**

- **AC-TRX-017-01 — Last 7 days**
  Given today is 2026-03-10 and transactions on 2026-03-03 and 2026-03-04
  When the user picks 7D
  Then the transaction of 2026-03-04 is listed and the one of 2026-03-03 is not
- **AC-TRX-017-02 — Not affected by the month start day**
  Given month start day 15 and today 2026-03-10
  When the user picks 30D
  Then transactions from 2026-02-09 onwards are listed

**Edge cases**
- 6M and 1Y count calendar months back from today (2026-03-10 → from 2025-09-11 and 2025-03-11).

**Assumptions**
- Window boundaries are a team proposal.

**Traceability:** FR-TRX-017 · DEC-022 · SRC L72

### FR-TRX-018 — Calendar period filter with navigation

**Description:** Today, this week, this month or this year, with previous and next.

**Actor:** user · **Trigger:** choosing a calendar period or navigating

**Preconditions**
- None.

**Main flow**
1. The user picks the kind; the system shows the current period (BR-TRX-020).
2. Previous / next move one unit of that kind.

**Alternative and error flows**
- **A1 — Future periods**: allowed; they list nothing unless planned payments are shown.

**Postconditions**
- The selection replaces any other period filter.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| kind | enum | yes | day, week, month, year | — | BR-TRX-020 |
| offset | integer | yes | any | 0 | BR-TRX-020 |

**Acceptance criteria**

- **AC-TRX-018-01 — Week starts Monday (BR-TRX-020)**
  Given today is Wednesday 2026-03-11
  When the user picks "this week"
  Then the period is Monday 2026-03-09 to Sunday 2026-03-15
- **AC-TRX-018-02 — Month with start day (BR-TRX-020)**
  Given month start day 15 and today 2026-03-10
  When the user picks "this month"
  Then the period is 2026-02-15 to 2026-03-14
- **AC-TRX-018-03 — Start day missing in the month (BR-TRX-020, BR-SET-004)**
  Given month start day 31 and today 2026-02-20
  When the user picks "this month"
  Then the period is 2026-01-31 to 2026-02-27, and "next" gives 2026-02-28 to 2026-03-30
- **AC-TRX-018-04 — Previous year (BR-TRX-020)**
  Given today is 2026-03-10
  When the user picks "this year" and then "previous"
  Then the period is 2025-01-01 to 2025-12-31

**Edge cases**
- Days follow the device time zone; a transaction at 23:30 local time belongs to that local day.

**Traceability:** FR-TRX-018 · BR-TRX-020, BR-SET-004 · DEC-022 · SRC L74

### FR-TRX-019 — Custom date range filter

**Description:** Transactions between two chosen dates, both included.

**Actor:** user · **Trigger:** choosing start and end dates

**Preconditions**
- None.

**Main flow**
1. The user picks start and end dates.
2. The system validates (BR-TRX-019) and lists transactions from start 00:00 to end 23:59:59 local time.

**Alternative and error flows**
- **A1 — Start after end** (BR-TRX-019): the range is not applied.

**Postconditions**
- The range replaces any other period filter.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| start, end | date | yes | start ≤ end | — | BR-TRX-019 |

**Acceptance criteria**

- **AC-TRX-019-01 — Both dates included (BR-TRX-019)**
  Given transactions on 2026-03-01 and 2026-03-05 at 23:50
  When the range is 2026-03-01 to 2026-03-05
  Then both are listed
- **AC-TRX-019-02 — Invalid range (BR-TRX-019)**
  Given a user choosing a range
  When start is 2026-03-06 and end 2026-03-05
  Then the range is not applied
- **AC-TRX-019-03 — Single day (BR-TRX-019)**
  Given a user choosing a range
  When start and end are both 2026-03-05
  Then the transactions of 2026-03-05 are listed

**Edge cases**
- None.

**Traceability:** FR-TRX-019 · BR-TRX-019 · SRC L76

### FR-TRX-020 — Account filter

**Description:** All accounts or a chosen selection.

**Actor:** user · **Trigger:** opening the account filter

**Preconditions**
- None.

**Main flow**
1. The system lists "All" and every account, with search (BR-XCT-012).
2. The user selects "All" or one or more accounts; transfers show if either account is selected.

**Alternative and error flows**
- **A1 — Empty selection**: deselecting the last account returns to "All".

**Postconditions**
- The selection is part of the filter state.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| accounts | references | yes | all or ≥ 1 account | all | BR-XCT-012 |

**Acceptance criteria**

- **AC-TRX-020-01 — Selected accounts only**
  Given transactions in "Wallet", "Checking" and "Savings"
  When the user selects "Wallet" and "Savings"
  Then only their transactions are listed
- **AC-TRX-020-02 — Transfers of a selected account**
  Given a transfer from "Checking" to "Savings"
  When only "Savings" is selected
  Then the transfer is listed
- **AC-TRX-020-03 — Search accounts (BR-XCT-012)**
  Given accounts "Bank savings" and "Wallet"
  When the user searches "wal" in the account filter
  Then only "Wallet" is listed

**Edge cases**
- Deleted accounts never appear (they cannot have transactions).

**Traceability:** FR-TRX-020 · BR-XCT-012 · SRC L78-80

### FR-TRX-021 — Transaction kind filter

**Description:** One of none, no transfers, from planned payments.

**Actor:** user · **Trigger:** choosing the kind

**Preconditions**
- None.

**Main flow**
1. The user picks one option (BR-TRX-021).
2. The system applies it.

**Alternative and error flows**
- None.

**Postconditions**
- Exactly one option is active.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| kind | enum | yes | none, no transfers, from planned payments | none | BR-TRX-021 |

**Acceptance criteria**

- **AC-TRX-021-01 — No transfers (BR-TRX-021)**
  Given an income, an expense and a transfer
  When the user picks "no transfers"
  Then the income and the expense are listed
- **AC-TRX-021-02 — From planned payments (BR-TRX-021)**
  Given an expense recorded manually and one created by confirming "Rent"
  When the user picks "from planned payments"
  Then only the "Rent" expense is listed
- **AC-TRX-021-03 — Unknown does not exist (BR-TRX-021)**
  Given the kind filter
  When the user opens it
  Then the options are exactly none, no transfers and from planned payments

**Edge cases**
- Installment confirmations come from planned payments and are listed by "from planned payments".

**Traceability:** FR-TRX-021 · BR-TRX-021 · DEC-031 · SRC L82

### FR-TRX-022 — Combined, immediate filters

**Description:** Period, accounts, kind and search combine, and every change applies at once.

**Actor:** user · **Trigger:** any filter change

**Preconditions**
- None.

**Main flow**
1. The user changes any filter.
2. The system re-lists with all filters combined (AND), without closing the filter panel.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| filters | filter state | yes | section 2 | defaults | — |

**Acceptance criteria**

- **AC-TRX-022-01 — All filters combined**
  Given March transactions: a "Wallet" expense, a "Wallet" transfer and a "Checking" expense
  When the user sets "this month" (March), account "Wallet" and "no transfers"
  Then only the "Wallet" expense is listed
- **AC-TRX-022-02 — Immediate**
  Given the filter panel open
  When the user changes the account filter
  Then the list updates without the user closing the panel

**Edge cases**
- None.

**Traceability:** FR-TRX-022 · SRC L78, L84

### FR-TRX-023 — Keep the history filters

**Description:** Filters survive leaving and returning to the history during the session, except the account filter set from an account detail.

**Actor:** system · **Trigger:** opening, leaving and returning to the history; starting the app

**Preconditions**
- None.

**Main flow**
1. When the user leaves the history and returns, the system restores the filter state.
2. When the app starts, the filter state is reset to defaults.
3. When the history is opened from an account detail, the system sets the account filter to that account; on returning to the account detail, it clears that account filter (BR-TRX-016).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-TRX-016 |

**Acceptance criteria**

- **AC-TRX-023-01 — Kept between visits (BR-TRX-016)**
  Given the history filtered by "30D" and "no transfers"
  When the user goes to the home and back to the history
  Then both filters are still applied
- **AC-TRX-023-02 — Reset on app start (BR-TRX-016)**
  Given the history filtered by "30D"
  When the app is closed and started again
  Then the history has no filter
- **AC-TRX-023-03 — Account detail filter cleared (BR-TRX-016)**
  Given the history opened from the detail of "Wallet"
  When the user returns to the detail and later opens the history from the navigation
  Then the history has no account filter

**Edge cases**
- Other filters set while coming from an account detail (for example a period) are kept.

**Traceability:** FR-TRX-023 · BR-TRX-016 · SRC L20, L194

### FR-TRX-024 — View a transaction

**Description:** Opening a transaction shows all its data and the edits it allows.

**Actor:** user · **Trigger:** opening a transaction

**Preconditions**
- The transaction is not deleted.

**Main flow**
1. The system shows every attribute (type, amount, accounts, category, note, tags, counterparty, payment method, warranty, gross amount, installments, date and time, origin).
2. The system offers full editing if BR-TRX-010 holds, or editing of note, category and tags otherwise (BR-TRX-011), and deletion only if BR-TRX-010 holds.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| transaction | reference | yes | — | — | BR-TRX-010, BR-TRX-011 |

**Acceptance criteria**

- **AC-TRX-024-01 — Latest transaction offers everything**
  Given an expense that is the latest of "Wallet"
  When the user opens it
  Then full editing and deletion are offered
- **AC-TRX-024-02 — Older transaction limited**
  Given an expense in "Wallet" followed by a newer income in "Wallet"
  When the user opens the expense
  Then only editing of note, category and tags is offered, and deletion is not

**Edge cases**
- A pending (offline) transaction that is the latest can be edited before upload (BR-XCT-005).

**Traceability:** FR-TRX-024 · BR-TRX-010, BR-TRX-011 · DEC-003

### FR-TRX-025 — Edit the latest transaction

**Description:** A transaction that is the latest of every account it affects can change any field except its timestamp.

**Actor:** user · **Trigger:** saving a full edit

**Preconditions**
- The transaction is the latest of every account it affects (BR-TRX-009, BR-TRX-010).

**Main flow**
1. The user changes any fields (type, amount, accounts, category, details).
2. The system validates them as for a new transaction. An amount in another currency is computed with the rate of the transaction's date, and only when the amount, its currency or the account changes (BR-TRX-027).
3. If amount, type or accounts changed, the system reverts the original effect on every account and applies the new effect, checking every bound on the result (BR-TRX-012, BR-TRX-008); a new account must also have no newer transaction.
4. The system asks to confirm (BR-XCT-010); the user confirms; the change is saved in one operation.

**Alternative and error flows**
- **A1 — No longer the latest** (BR-TRX-010): the edit is rejected (for example, another device recorded a newer transaction).
- **A2 — Bound broken** (BR-TRX-008): rejected; nothing changes.
- **A3 — New account has newer transactions** (BR-TRX-012): rejected.

**Postconditions**
- recordedAt unchanged; balances reflect the edited transaction.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| any field of FR-TRX-001 to FR-TRX-003 | — | — | same bounds | current value | BR-TRX-012 |

**Acceptance criteria**

- **AC-TRX-025-01 — Lower the amount of the latest expense (BR-TRX-012)**
  Given "Wallet" at 50,000.00 after its latest expense of 30,000.00
  When the user changes the amount to 20,000.00 and confirms
  Then "Wallet" has 60,000.00
- **AC-TRX-025-02 — Not the latest (BR-TRX-009, BR-TRX-010)**
  Given an income A of 10,000.00 and then an expense B of 10,000.00 in "Wallet"
  When the user tries to change A's amount to 8,000.00
  Then the edit is not offered, so "Wallet" can never end at −2,000.00
- **AC-TRX-025-03 — Edit that would go negative (BR-TRX-008)**
  Given "Wallet" at 10,000.00 after its latest expense of 10,000.00 (20,000.00 before it)
  When the user changes that expense to 25,000.00
  Then the edit is rejected, because "Wallet" would end at −5,000.00, and "Wallet" stays at 10,000.00
- **AC-TRX-025-04 — Move an expense to another account (BR-TRX-012)**
  Given "Wallet" 40,000.00 whose latest is an expense of 10,000.00, and "Checking" 100,000.00 with no newer transaction than that expense
  When the user moves the expense to "Checking" and confirms
  Then "Wallet" has 50,000.00 and "Checking" 90,000.00
- **AC-TRX-025-05 — Move to an account with newer transactions (BR-TRX-012)**
  Given the expense of AC-TRX-025-04 and a newer income in "Checking"
  When the user tries to move the expense to "Checking"
  Then the edit is rejected
- **AC-TRX-025-06 — Transfer latest in one account only (BR-TRX-010)**
  Given a transfer from "Checking" to "Savings" followed by an expense in "Checking"
  When the user opens the transfer
  Then only note and tags can be edited
- **AC-TRX-025-07 — Confirmation (BR-XCT-010)**
  Given a full edit in progress
  When the user cancels and confirms the cancellation
  Then the transaction is unchanged
- **AC-TRX-025-08 — Another field of an amount in another currency (BR-TRX-027)**
  Given an expense of 10.00 USD recorded as 40,000.00 COP, and a rate that is now 1 USD = 5,000.00 COP
  When the user changes only its note and confirms
  Then the expense is still 40,000.00 COP and 10.00 USD

**Edge cases**
- Changing an expense on "Visa" with installments: amount and installments change the plan only if no installment was confirmed; otherwise not the latest anyway.
- Changing type from expense to income switches the category type: a new category is required.

**Assumptions**
- Requiring the destination account to have no newer transaction (BR-TRX-012) is a team proposal.

**Traceability:** FR-TRX-025 · BR-TRX-008, BR-TRX-009, BR-TRX-010, BR-TRX-012, BR-XCT-010 · DEC-002, DEC-003 · SRC L125-128

### FR-TRX-026 — Edit note, category and tags of any transaction

**Description:** Reclassification is always possible; it updates statistics and budgets.

**Actor:** user · **Trigger:** saving a limited edit

**Preconditions**
- The transaction is not deleted.

**Main flow**
1. The user changes note, category (not for transfers, BR-TRX-024) or tags.
2. The system validates them (BR-CAT-008, BR-TRX-006, BR-XCT-004).
3. The system asks to confirm; the user confirms; the system saves and recalculates the affected statistics and budgets (BR-TRX-014).

**Alternative and error flows**
- **A1 — Other field on an older transaction** (BR-TRX-011): not editable.

**Postconditions**
- Balances unchanged.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| note | text | no | ≤ 500 | current | BR-XCT-004 |
| category | reference | income/expense | matching type | current | BR-CAT-008 |
| tags | references | no | 0–3 | current | BR-TRX-006 |

**Acceptance criteria**

- **AC-TRX-026-01 — Reclassify an old expense (BR-TRX-011, BR-TRX-014)**
  Given a January expense of 200,000.00 in "Restaurant, fast food", no longer the latest, and a January budget for "Groceries" with 100,000.00 spent
  When the user changes its category to "Groceries" and confirms
  Then January "Groceries" spending is 300,000.00, "Restaurant, fast food" drops by 200,000.00, and balances do not change
- **AC-TRX-026-02 — Amount not editable on an old transaction (BR-TRX-011)**
  Given an expense that is not the latest of its account
  When the user edits it
  Then the amount cannot be changed
- **AC-TRX-026-03 — Confirmation (BR-XCT-010)**
  Given a note change in progress
  When the user cancels and confirms the cancellation
  Then the note is unchanged
- **AC-TRX-026-04 — No category on a debt movement (BR-DBT-010)**
  Given a debt repayment that is not the latest of its account
  When the user tries to give it the category "Groceries"
  Then it is rejected and the repayment keeps no category

**Edge cases**
- Reclassifying across natures moves the expense between "must", "need" and "want" statistics.
- Category change on an installment purchase does not change its plan.

**Traceability:** FR-TRX-026 · BR-TRX-011, BR-TRX-014, BR-XCT-010 · DEC-003

### FR-TRX-027 — Delete the latest transaction

**Description:** A transaction that is the latest of every account it affects can be soft-deleted.

**Actor:** user · **Trigger:** deleting a transaction

**Preconditions**
- The transaction is the latest of every account it affects (BR-TRX-010).

**Main flow**
1. The user asks to delete.
2. The system re-checks that reverting its effect keeps every account within bounds (BR-TRX-008). Because the transaction is the latest of every account it affects, reverting restores balances that were already valid; the check guards against changes accepted meanwhile from another device.
3. The system asks to confirm, stating that it cannot be undone (BR-XCT-010, BR-TRX-013).
4. The system marks it deleted, reverts its effect, and the previous transaction of each account becomes its latest.

**Alternative and error flows**
- **A1 — Not the latest** (BR-TRX-010): deletion not offered.
- **A2 — Changed meanwhile** (BR-TRX-008, BR-XCT-008): if another device recorded a newer transaction first, the transaction is no longer the latest and the deletion is rejected.

**Postconditions**
- The transaction no longer counts anywhere; it stays stored.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| transaction | reference | yes | latest of all its accounts | — | BR-TRX-010 |

**Acceptance criteria**

- **AC-TRX-027-01 — Delete the latest expense (BR-TRX-013)**
  Given "Wallet" at 50,000.00 after its latest expense of 30,000.00
  When the user deletes the expense and confirms
  Then "Wallet" has 80,000.00, the expense disappears from history and statistics, and the previous transaction is the latest of "Wallet"
- **AC-TRX-027-02 — Not the latest (BR-TRX-009, BR-TRX-010)**
  Given an expense followed by a newer expense in the same account
  When the user opens the first expense
  Then deletion is not offered
- **AC-TRX-027-03 — Deletion restores the previous balance (BR-TRX-008, BR-TRX-013)**
  Given a cash account created with 0.00 whose only transaction is an income of 50,000.00
  When the user deletes the income and confirms
  Then the account has 0.00 and no transaction counts for it
- **AC-TRX-027-04 — Transfer deletion checks both accounts (BR-TRX-008, BR-TRX-010)**
  Given "Checking" 100,000.00 transfers 100,000.00 to "Savings" (0.00), the transfer is the latest of both
  When the user deletes it and confirms
  Then "Checking" has 100,000.00 and "Savings" 0.00
- **AC-TRX-027-05 — Confirmation (BR-XCT-010)**
  Given a deletion requested
  When the user does not confirm
  Then nothing changes

**Edge cases**
- Deleting a purchase with an Active plan and no confirmed installment cancels the plan (FR-ACC-014).
- Deleting the record that closed a debt reopens it (FR-DBT-009).
- Deleting a transaction created by confirming a planned payment returns that occurrence to pending.

**Assumptions**
- No undo (BR-TRX-013) is a team proposal.

**Traceability:** FR-TRX-027 · BR-TRX-008, BR-TRX-009, BR-TRX-010, BR-TRX-013, BR-XCT-010 · DEC-002, DEC-003 · SRC L125-128

### FR-TRX-028 — Installments on a credit card expense

**Description:** A credit card expense asks for installments; more than one generates a plan.

**Actor:** user · **Trigger:** recording an expense on a credit card account

**Preconditions**
- The account is a credit card with rate data (FR-ACC-011).

**Main flow**
1. The system asks for the number of installments (BR-TRX-022).
2. The expense is recorded for its full amount (the card's debt grows by it).
3. With more than one installment, the system generates the plan (FR-ACC-014).

**Alternative and error flows**
- **A1 — Out of range** (BR-TRX-022): rejected.

**Postconditions**
- The plan's installments appear as planned payments.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| installments | integer | yes | 1–60 | what the card remembers, or 1 | BR-TRX-022 |

**Acceptance criteria**

- **AC-TRX-028-01 — Installments asked only on credit cards (BR-TRX-022)**
  Given a user recording an expense on "Checking"
  When they fill the expense
  Then no installments are asked
- **AC-TRX-028-02 — Range (BR-TRX-022)**
  Given an expense on "Visa"
  When the user enters 61 installments
  Then it is rejected; 60 is accepted
- **AC-TRX-028-03 — Full amount charged at once (BR-TRX-022)**
  Given "Visa" with balance 0.00 and credit limit 3,000,000.00
  When the user records an expense of 1,200,000.00 in 3 installments
  Then "Visa" has −1,200,000.00 immediately and 3 installment occurrences exist

**Edge cases**
- Expense above available credit → rejected before any plan exists (BR-ACC-004).

**Traceability:** FR-TRX-028 · BR-TRX-022 · DEC-044, DEC-046, DEC-295 · SRC L192

### FR-TRX-029 — Cash advance with installments

**Description:** A transfer from a credit card to another account is a cash advance; more than one installment generates a plan.

**Actor:** user · **Trigger:** recording a transfer whose source is a credit card

**Preconditions**
- The source account is a credit card with rate data.

**Main flow**
1. The system asks for the number of installments (BR-TRX-022) and, with more than one, shows what they will be and the interest in total, or that the card has no rate.
2. The system checks the card's available credit (BR-ACC-004) and records the transfer with its automatic description (DEC-174).
3. With more than one installment, the system generates the plan (FR-ACC-014).

**Alternative and error flows**
- **A1 — Above available credit** (BR-ACC-004): rejected.
- **A2 — Out of range** (BR-TRX-022): rejected.

**Postconditions**
- The destination account received the money; the card's debt grew.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| installments | integer | yes | 1–60 | what the card remembers, or 1 | BR-TRX-022 |

**Acceptance criteria**

- **AC-TRX-029-01 — Cash advance in installments (BR-TRX-022)**
  Given "Visa" with balance 0.00, credit limit 2,000,000.00 at monthly 2%, and "Wallet" 0.00
  When the user transfers 500,000.00 from "Visa" to "Wallet" in 2 installments
  Then "Visa" has −500,000.00, "Wallet" 500,000.00, and installments of 257,524.75 and 257,524.76 are planned
- **AC-TRX-029-02 — Above available credit (BR-ACC-004)**
  Given "Visa" with balance −1,800,000.00 and credit limit 2,000,000.00
  When the user tries a cash advance of 200,000.01
  Then it is rejected
- **AC-TRX-029-03 — What it will cost, before recording it (BR-ACC-013, DEC-230)**
  Given "Visa" at monthly 3% for cash advances, on December 10, 2026
  When the user fills in a cash advance of 500,000.00 in 2 installments
  Then, before confirming, they see that the card lends the money, 2 installments of 261,305.42, on January 10 and on February 10, 2027, and 22,610.84 of interest in total
- **AC-TRX-029-04 — Its description (DEC-174)**
  Given the note "For the trip" in a cash advance of 500,000.00 from "Visa"
  When it is recorded
  Then its note is the automatic description of the advance, and "For the trip" on the next line
- **AC-TRX-029-05 — One installment (BR-TRX-032, DEC-271)**
  Given "Visa" at monthly 3% for cash advances
  When the user records a cash advance of 300,000.00 in 1 installment
  Then one installment of 309,000.00 is planned, 9,000.00 of it interest

**Edge cases**
- A transfer from a credit card to another credit card is also a cash advance.

**Traceability:** FR-TRX-029 · BR-TRX-022, BR-TRX-032, BR-ACC-004, BR-ACC-013 · DEC-044, DEC-046, DEC-174, DEC-230, DEC-271, DEC-295 · SRC L192

### FR-TRX-030 — Repeat a transaction

**Description:** A frequent transaction is recorded again without filling it again.

**Actor:** user · **Trigger:** repeating a transaction they recorded by hand or that came from a planned payment

**Main flow**
1. The system proposes a new transaction with the data of the chosen one.
2. The user changes what they want and records it (FR-TRX-001 to FR-TRX-003).

**Alternative and error flows**
- **A1 — Account or category not offered** (BR-ACC-026, BR-CAT-006): it comes empty and the user chooses another.

**Postconditions**
- A new transaction exists; the first one did not change.

**Acceptance criteria**

- **AC-TRX-030-01 — Same data, today (BR-TRX-007, BR-TRX-030)**
  Given an expense of 10.00 with a note and a tag that happened on 2026-12-04
  When the user repeats it on 2026-12-20
  Then a new expense is proposed with the same amount, account, category, note and tag, which happens on 2026-12-20

**Traceability:** FR-TRX-030 · BR-TRX-007, BR-TRX-030 · DEC-259

### FR-TRX-031 — Record money that comes back from an expense

**Description:** A purchase is returned, or the card gives part of it back, and the expense counts for less.

**Actor:** user · **Trigger:** recording a refund or a cashback from an expense

**Preconditions**
- The expense was recorded by the user, by hand or from a planned payment, and is not deleted.

**Main flow**
1. The user gives the amount and, for a credit card account, whether it is a refund or cashback.
2. The system records it with the present timestamp as money that enters the account of the expense, with the category and the note of the expense.
3. The system keeps in the expense how much came back; statistics, budgets and group budgets count the rest.
4. For a credit card account, the system lowers what is owed of the expense and, with what is left over, the other debts of the card (BR-TRX-031). Before it, the user sees how the next payments change (FR-ACC-037).

**Alternative and error flows**
- **A1 — More than what is left** (BR-TRX-031): nothing is recorded.
- **A2 — All of it already came back** (BR-TRX-031): nothing is recorded.
- **A3 — Not an expense of the user, or one divided with others** (BR-TRX-031): nothing is recorded.
- **A4 — Disabled account** (BR-ACC-026): nothing is recorded.
- **A5 — Dividing an expense with a refund** (BR-TRX-031): it is not divided.

**Data**

| Field | Type | Required | Validation | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01 to what has not come back | none | BR-TRX-031 |
| cashback | yes/no | no | credit card accounts | no | BR-TRX-031 |

**Postconditions**
- The balance of the account goes up by the amount; the refund is its latest transaction.

**Acceptance criteria**

- **AC-TRX-031-01 — A part comes back (BR-TRX-031)**
  Given an account with 500,000.00 and an expense of 100,000.00 on it
  When 40,000.00 are refunded
  Then the account holds 440,000.00, the expense keeps 40,000.00 as refunded and the refund has its category and note
- **AC-TRX-031-02 — Order of recording (BR-TRX-009, BR-TRX-010, BR-TRX-031)**
  Given that expense and its refund
  When the user edits every field of the expense, or deletes it
  Then it is refused, because the refund is the latest transaction of the account
  And after deleting the refund the expense can be deleted
- **AC-TRX-031-03 — Limit (BR-TRX-031)**
  Given an expense of 100,000.00 with 40,000.00 refunded
  When 60,000.01 are refunded
  Then it is refused; 60,000.00 are accepted, and nothing more after that
- **AC-TRX-031-04 — What cannot be refunded (BR-TRX-031)**
  Given an income, a debt movement and an expense divided with another person
  When a refund of each one is recorded
  Then the three are refused; and an expense with a refund cannot be divided
- **AC-TRX-031-05 — Card purchase in installments (BR-TRX-031, BR-ACC-013)**
  Given a purchase of 1,200,000.00 in 3 installments at 2 % a month with none paid
  When 600,000.00 are refunded
  Then the 3 installments keep their dates and are 208,052.80 but the last one, 208,052.81, with 12,000.00, 8,078.94 and 4,079.47 of interest
  And deleting the refund returns the installments as they were
- **AC-TRX-031-06 — Refund already spent (BR-ACC-004, BR-TRX-010)**
  Given a refund whose money was spent after it
  When the user deletes the refund
  Then it is refused until the later expense is deleted
- **AC-TRX-031-07 — What was really spent (BR-TRX-031, BR-BUD-004)**
  Given an expense of 100,000.00 with 40,000.00 refunded
  When spending, income and budgets are calculated
  Then the spending is 60,000.00 on the day of the expense and there is no income
- **AC-TRX-031-08 — The category stays an expense one (BR-TRX-031, BR-CAT-011)**
  Given a category used only by an expense with a refund
  When the user edits the category keeping its type
  Then it is accepted
- **AC-TRX-031-09 — Installments that go down (BR-TRX-031, BR-ACC-013)**
  Given that purchase of AC-TRX-031-05 on a card whose installments go down
  When 600,000.00 are refunded
  Then the 3 installments have 200,000.00 of principal each and 12,000.00, 8,000.00 and 4,000.00 of interest
- **AC-TRX-031-10 — What is left over lowers the others (BR-TRX-031, BR-ACC-044)**
  Given a card cut on day 15 and paid on day 5, at 2 % a month for purchases and 2.5 % for cash advances, with a purchase of 600,000.00 in 6 installments and a cash advance of 400,000.00 in 36, both of 2026-10-10 and with 2 installments paid
  When the 600,000.00 are refunded on 2026-12-20
  Then nothing is pending of the purchase, of which 407,866.71 were, and the 192,133.29 left over lower the cash advance: its 34 installments keep their dates and are of 8,525.47 but the last one, 8,525.41
  And deleting the refund returns both as they were
- **AC-TRX-031-11 — Something that was already paid (BR-TRX-031)**
  Given the card "Visa" of FR-ACC-042, where 100,000.00 were bought in one installment on 2026-12-14 and a transfer of that day paid them
  When 60,000.00 and then 40,000.00 are refunded
  Then the 10 installments of the laptop are of 38,867.35 but the last one, 38,867.33
- **AC-TRX-031-12 — Nothing else is owed (BR-TRX-031)**
  Given that card with only the purchase of AC-TRX-031-10
  When the 600,000.00 are refunded
  Then nothing is pending and 192,133.29 are in favor of the user
- **AC-TRX-031-13 — Debts without interest (BR-TRX-031, BR-ACC-044)**
  Given that card with the purchase of AC-TRX-031-10, 400,000.00 bought in 4 installments free of interest on 2026-12-14 and 100,000.00 in one installment that day
  When the 600,000.00 are refunded
  Then 100,000.00 of what is left over pay what has no installments and 92,133.29 lower the purchase free of interest: 76,966.68 each month but the last one, 76,966.67

**Edge cases**
- With some installments already paid, a full refund ends the pending ones and what was paid lowers the other debts of the card; without any, it is in favor of the user.
- A device that does not have yet how another debt of the card is charged records no refund that reaches it, and says so.
- A refund recorded after other transactions of the account is still the latest one: it is a new transaction.

**Traceability:** FR-TRX-031 · BR-TRX-031, BR-TRX-009, BR-TRX-010, BR-ACC-004, BR-ACC-013, BR-ACC-026, BR-ACC-044, BR-BUD-004 · DEC-263, DEC-295, DEC-307

### FR-TRX-032 — Interest of a card purchase

**Description:** Installments offered at 0 % by the shop or the bank, and cards that charge interest even in one installment.

**Actor:** user · **Trigger:** recording or editing a credit card purchase

**Main flow**
1. The system proposes that a purchase in several installments has interest and one in a single installment does not.
2. The user can say the opposite.
3. The system creates its installments with the interest of the card or with principal only; a purchase in one installment without interest has no plan.

**Alternative and error flows**
- **A1 — Not a card purchase** (BR-TRX-032): the transaction is not saved.

**Postconditions**
- The plan of a purchase without interest has rate 0.

**Acceptance criteria**

- **AC-TRX-032-01 — Principal only (BR-TRX-032)**
  Given a card at 2 % a month
  When a purchase of 1,200,000.00 is recorded in 3 installments free of interest
  Then there are 3 installments of 400,000.00 with no interest
  And edited to have interest, the first one has 24,000.00
- **AC-TRX-032-02 — Only card purchases (BR-TRX-032)**
  Given a cash advance in 6 installments
  When it is marked as free of interest
  Then it is refused
- **AC-TRX-032-03 — One installment with interest (BR-TRX-032)**
  Given a card at 2 % a month
  When a purchase of 1,200,000.00 is recorded on 2026-01-15 in 1 installment with interest
  Then one installment of 1,224,000.00 is planned for 2026-02-15
  And edited to have no interest, it has none

**Traceability:** FR-TRX-032 · BR-TRX-032, BR-ACC-013, BR-TRX-022 · DEC-264, DEC-271

### FR-TRX-033 — Cost of a transfer

**Description:** What the bank charges for a transfer is recorded with it.

**Actor:** user · **Trigger:** recording a transfer or a cash advance

**Main flow**
1. The user gives the transfer and, optionally, its cost.
2. The system records the cost as an expense of the source account and then the transfer.

**Alternative and error flows**
- **A1 — The account does not cover both** (BR-ACC-004): nothing is recorded.
- **A2 — Joint account** (BR-TRX-033): the cost is not asked.

**Data**

| Field | Type | Required | Validation | Default | Rule |
|---|---|---|---|---|---|
| cost | money | no | 0.01–999,999,999.00 | none | BR-TRX-033 |

**Postconditions**
- The transfer is the latest transaction of its accounts.

**Acceptance criteria**

- **AC-TRX-033-01 — Both at once (BR-TRX-033, BR-TRX-009)**
  Given "Savings" with 50,000.00 and "Wallet" with 0.00
  When 10,000.00 are transferred with a cost of 200.00
  Then "Savings" has 39,800.00 and "Wallet" 10,000.00, the transfer is the latest of both, and taking it back leaves 50,000.00 and 0.00
- **AC-TRX-033-02 — All or nothing (BR-ACC-004)**
  Given "Savings" with 10,000.00
  When 10,000.00 are transferred with a cost of 200.00
  Then it is refused and no movement is recorded
- **AC-TRX-033-03 — Cash advance (BR-TRX-026)**
  Given a credit card with nothing owed
  When an advance of 20,000.00 is taken with a cost of 500.00
  Then the card owes 20,500.00, and the cost is an expense paid with the card

**Traceability:** FR-TRX-033 · BR-TRX-033, BR-TRX-003, BR-TRX-009, BR-TRX-026, BR-ACC-004 · DEC-269

### FR-TRX-034 — Cashback of a credit card

**Description:** What the bank gives back for the purchases of the month lowers what the card owes.

**Actor:** user · **Trigger:** the statement of the card has a credit for cashback

**Main flow**
1. The user gives the amount on the card.
2. The system records it as an income of the card, its newest transaction (BR-TRX-034).

**Alternative and error flows**
- **A1 — Not a credit card, or an amount out of range** (BR-TRX-034, BR-TRX-001): rejected.
- **A2 — Disabled account** (BR-ACC-026): rejected.

**Data**

| Field | Type | Required | Validation | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.99 | — | BR-TRX-001 |

**Postconditions**
- The card owes that much less.

**Acceptance criteria**

- **AC-TRX-034-01 — Lowers what is owed (BR-TRX-034)**
  Given a credit card that owes 300,000.00
  When a cashback of 35,000.00 is recorded
  Then the card owes 265,000.00 and the cashback is an income in "Refunds"; deleting it while it is the latest leaves 300,000.00, and any other income on the card is still rejected

**Traceability:** FR-TRX-034 · BR-TRX-034, BR-TRX-003, BR-TRX-009, BR-ACC-026 · DEC-273
