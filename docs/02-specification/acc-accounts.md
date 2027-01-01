# ACC — Accounts: specification

> Detailed specification of the accounts domain.
> Requirements: `../01-elicitation/domains/acc-accounts.md`.

## 1. Overview

The accounts domain keeps the places where the user holds or owes money. It owns each account's data,
its balance and the rules that protect it (no negative balances except on debt-type accounts, checks
per account), the balance alerts, exclusion from statistics, the credit card, loan and mortgage data,
and the engine that turns a purchase, cash advance or loan into an installment plan.

It depends on currencies (CUR) for conversions, on transactions (TRX) for every balance change, on
planned payments (PLN) to hold installments, and on notifications (NOT) to deliver alerts. It feeds
home (HOM), statistics (STA), goals (GOL), budgets (BUD) and debts (DBT).

Monetary amounts in examples use "1,234.56" notation; the user's number format only changes display.

## 2. Entities

### Account

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User who owns the account | reference | yes | — | — | system |
| name | Display name | text | yes | 1–30 characters, spaces counted; unique per owner ignoring case and accents (BR-ACC-001) | — | user |
| description | What the account is for | text | no | 0–500 characters, spaces counted (BR-ACC-002, DEC-167) | empty | user |
| type | Account type | enum | yes | general, cash, checking, credit card, savings, bonus, insurance, investment, loan, mortgage; locked after the first transaction (BR-ACC-008) | — | user |
| currency | Currency of the account | currency code | yes | one of the user's currencies; locked after the first transaction | — | user |
| color | Display color | text | yes | hexadecimal `#RRGGBB` | — | user |
| initialBalance | Balance at creation | money | yes | BR-ACC-003; locked after the first transaction | 0.00 | user |
| balance | Current balance | money | yes | initialBalance + effect of every non-deleted transaction; BR-ACC-004 | initialBalance | system |
| excludedFromStatistics | Left out of statistics | boolean | yes | — | false | user |
| minimumAlertEnabled | Minimum balance alert on | boolean | yes | — | false; false for loan and mortgage | user |
| minimumAlertThreshold | Threshold of the minimum alert | money | if enabled | 0.00 to 999,999,999.99 | 0.00 | user |
| maximumAlertEnabled | Maximum balance alert on | boolean | yes | — | false | user |
| maximumAlertThreshold | Threshold of the maximum alert | money | if enabled | 0.01 to 999,999,999.99 | — | user |
| creditLimit | Credit limit (credit card only) | money | credit card | 0.01 to 999,999,999.99 | — | user |
| interestRate | Interest rate (credit card, loan, mortgage) | percentage | those types | 0 to 100, up to four decimals | — | user |
| rateType | How the rate is expressed | enum | those types | EA, MV, NAMV | — | user |
| termMonths | Term (loan, mortgage) | integer | those types | 1 to 480 | — | user |
| installmentMethod | How the installments of a credit card go | enum | no | the same every month, or going down (BR-ACC-037) | the same | user |
| firstInterestFree | Whether the first payment of a purchase has no interest | boolean | no | credit cards | no | user |
| advanceInstallments, abroadInstallments, purchaseInstallments | Installments the bank sets for cash advances, purchases in another currency and other purchases | integer | no | credit cards, 1–60 | — | user |
| interestInOne | Whether a purchase in one installment has interest | boolean | no | credit cards | no | user |
| statement | What the user said that the last closed statement asks for: the day its payment is due, how much more interest and how much late interest it has than what was calculated, and the debt of which it only has the interest | group | no | credit cards with their days (BR-ACC-047) | what was calculated | user |
| createdAt / updatedAt | Timestamps | datetime | yes | UTC | — | system |

Derived values: **available credit** = creditLimit + balance (balance is ≤ 0 on credit cards);
**monthly rate** per BR-ACC-012.

### Alert state

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| account | Account | reference | yes | — | — | system |
| kind | minimum or maximum | enum | yes | — | — | system |
| armed | Whether the alert may fire on the next crossing | boolean | yes | — | true | system |

### Installment plan

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| account | Credit card, loan or mortgage account | reference | yes | debt-type account | — | system |
| origin | What generated the plan | reference | yes | a purchase (expense), a cash advance (transfer), a loan disbursement or the initial debt of a loan or mortgage | — | system |
| principal | Amount financed | money | yes | > 0 | — | system |
| installments | Number of installments | integer | yes | 1–60 for cards (BR-TRX-022); termMonths for loans and mortgages | — | user / account |
| monthlyRate | Monthly effective rate at creation | decimal | yes | ≥ 0; changes only when the user says so (BR-ACC-015) | — | system |
| method | Amortization method | enum | yes | fixed installment; constant principal for the cards whose installments go down (BR-ACC-037) | — | system |
| startDate | Date the plan starts | date | yes | date of the origin transaction | — | system |
| status | Lifecycle state | enum | yes | see section 3 | active | system |

### Installment

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| plan | Installment plan | reference | yes | — | — | system |
| number | Position in the plan | integer | yes | 1..installments | — | system |
| dueDate | Due date | date | yes | startDate + number months (BR-ACC-013, BR-ACC-014) | — | system |
| principal | Principal part | money | yes | ≥ 0 | — | system |
| interest | Interest part | money | yes | ≥ 0 | — | system |
| amount | principal + interest | money | yes | — | — | system |
| plannedPayment | Planned payment occurrence that holds it | reference | yes | — | — | system |

## 3. States

### Balance alert

```mermaid
stateDiagram-v2
    [*] --> Armed: alert enabled
    Armed --> Fired: balance change makes the condition true
    Fired --> Armed: balance change makes the condition false
    Armed --> [*]: alert disabled
    Fired --> [*]: alert disabled
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| Armed | Fired | balance change | minimum: value ≤ threshold; maximum: balance ≥ threshold | notification of the "accounts" type (FR-NOT-003) |
| Fired | Armed | balance change | condition false | none |
| any | (removed) | alert disabled | — | none |

For the minimum alert, "value" is the balance, or the available credit on credit cards (BR-ACC-006).
Changing the threshold re-evaluates the condition: if it is true the state becomes Fired without a
notification; otherwise Armed.

### Installment plan

```mermaid
stateDiagram-v2
    [*] --> Active: plan generated
    Active --> Completed: last installment confirmed or skipped
    Active --> Cancelled: origin transaction deleted
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| — | Active | purchase or cash advance with > 1 installment, loan disbursement, loan/mortgage created with debt | — | one planned payment occurrence per installment |
| Active | Completed | last occurrence confirmed or skipped | — | none |
| Active | Cancelled | origin transaction deleted (only possible while it is the latest, BR-TRX-010) | no installment confirmed yet | pending occurrences removed (BR-PLN-011) |

The origin of a plan with confirmed installments cannot be deleted, because the confirmation
transactions are newer on the same account (BR-TRX-010).

## 4. Domain invariants

- BR-ACC-001 — Account names are unique per user, ignoring case and accents.
- BR-ACC-004 — Balances are ≥ 0 except credit cards (≥ −credit limit) and loans and mortgages (no bound).
- BR-ACC-005 — Sufficiency is checked on the affected account only.
- BR-ACC-008 — Currency, type and initial balance are locked once the account has transactions.
- BR-ACC-009 — An account referenced by anything cannot be deleted.
- BR-ACC-015 — An installment plan keeps the rate it was created with unless the user says otherwise.
- BR-ACC-027 — A debit card always has a savings, checking or general account and no balance of its own; a credit card may have the one it is paid from.
- BR-ACC-030 — A card has at most one handling fee, in the currency of the account it is charged to.
- balance = initialBalance + Σ effects of non-deleted transactions, at all times.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| AccountCreated | an account is saved | HOM (default selection, BR-HOM-001) |
| AccountDeleted | an account is deleted | HOM (selection updated) |
| BalanceChanged | any transaction affecting the account is accepted | ACC alerts, STA, BUD, GOL |
| MinimumBalanceReached | minimum alert goes Armed → Fired | NOT |
| MaximumBalanceReached | maximum alert goes Armed → Fired | NOT |
| InstallmentPlanCreated | a plan is generated | PLN (occurrences), STA (recurring debt payments) |
| InstallmentPlanCancelled | the origin is deleted | PLN |

Alerts are evaluated when a balance change is accepted by the server (BR-XCT-008), so a change made
offline produces its alert after upload and only one notification is sent across devices.

## 6. Permissions

Only the owner can see, create, edit or delete an account and its plans. In the later group sharing
release, a member may share an account read-only (FR-GRP-004); nothing in this domain grants write
access to anyone else.

## 7. Functional requirements

### FR-ACC-001 — Create an account

**Description:** The user creates an account with its main data and, optionally, alerts and exclusion
from statistics. Debt-type accounts also need their credit data (FR-ACC-011, FR-ACC-012).

**Actor:** user · **Trigger:** the user asks to create an account

**Preconditions**
- The user is signed in (the operation works offline; BR-XCT-009).

**Main flow**
1. The user submits name, description, initial balance, currency, color, type and, optionally, alerts and exclusion.
2. The system validates every field (BR-ACC-001, BR-ACC-002, BR-ACC-003; for debt-type accounts BR-ACC-010 or BR-ACC-011).
3. The system asks the user to confirm the creation (BR-XCT-010).
4. The user confirms; the system records the account with balance = initial balance.
5. If the account is a loan or mortgage with a debt, the system generates its installment plan (FR-ACC-015).

**Alternative and error flows**
- **A1 — Invalid or duplicate name** (BR-ACC-001): at step 2 the system rejects the account and indicates the name.
- **A2 — Too long description** (BR-ACC-002): at step 2 the system rejects the account; an empty one is accepted (DEC-167).
- **A3 — Initial balance out of bounds** (BR-ACC-003): at step 2 the system rejects the value.
- **A4 — Cancel** (BR-XCT-010): at step 3 the user cancels; the system asks to confirm the cancellation and discards everything.

**Postconditions**
- The account exists with the given data and balance; alert states are Armed for enabled alerts.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 characters, unique ignoring case and accents | — | BR-ACC-001 |
| description | text | no | 0–500 characters | empty | BR-ACC-002 |
| initialBalance | money | yes | see BR-ACC-003 | 0.00 | BR-ACC-003 |
| currency | currency code | yes | one of the user's currencies | — | FR-CUR-002 |
| color | text | yes | `#RRGGBB` | — | FR-ACC-003 |
| type | enum | yes | 10 types | — | FR-ACC-002 |
| excludedFromStatistics | boolean | no | — | false | FR-ACC-006 |
| alerts | see FR-ACC-004, FR-ACC-005 | no | — | off | BR-ACC-006, BR-ACC-007 |

**Acceptance criteria**

- **AC-ACC-001-01 — Create a savings account**
  Given a user with no accounts
  When they create "Savings" with description "Emergency fund", initial balance 0.00, currency COP, color #2E7D32, type savings, and confirm
  Then the account "Savings" exists with balance 0.00 COP
- **AC-ACC-001-02 — Name at the length limit (BR-ACC-001)**
  Given a user with no accounts
  When they create an account named with 30 characters including spaces
  Then the account is created
- **AC-ACC-001-03 — Name above the limit (BR-ACC-001)**
  Given a user with no accounts
  When they try to create an account named with 31 characters
  Then the account is not created and the name is indicated as too long
- **AC-ACC-001-04 — Duplicate name ignoring case and accents (BR-ACC-001)**
  Given an account named "Ahorros"
  When the user tries to create an account named "ahórros"
  Then the account is not created and the name is indicated as duplicated
- **AC-ACC-001-05 — Description optional (BR-ACC-002, DEC-167)**
  Given a user creating an account
  When they leave the description empty
  Then the account is created with an empty description
- **AC-ACC-001-06 — Description at 500 characters (BR-ACC-002)**
  Given a user creating an account
  When the description has 500 characters including spaces
  Then it is accepted, and a 501-character description is rejected
- **AC-ACC-001-07 — Negative initial balance on a non-debt account (BR-ACC-003)**
  Given a user creating a cash account
  When the initial balance is −1.00
  Then the value is rejected
- **AC-ACC-001-08 — Maximum initial balance (BR-ACC-003)**
  Given a user creating a checking account
  When the initial balance is 999,999,999.99
  Then it is accepted, and 1,000,000,000.00 is rejected
- **AC-ACC-001-09 — Credit card starting with debt (BR-ACC-003)**
  Given a user creating a credit card account with credit limit 2,000,000.00
  When the initial balance is −1,500,000.00
  Then the account is created with balance −1,500,000.00 and available credit 500,000.00
- **AC-ACC-001-10 — Credit card debt above the limit (BR-ACC-003)**
  Given a user creating a credit card account with credit limit 2,000,000.00
  When the initial balance is −2,000,000.01
  Then the value is rejected
- **AC-ACC-001-11 — Cancel creation (BR-XCT-010)**
  Given a user who filled the account data
  When they cancel and confirm the cancellation
  Then no account is created

**Edge cases**
- Name made only of spaces → trimmed to empty, rejected (BR-XCT-004).
- Created offline → saved on the device and uploaded later; a duplicate name created on another device meanwhile makes the upload fail (BR-XCT-008).
- Initial balance typed as an expression → evaluated first (FR-XCT-001).

**Assumptions**
- Uniqueness ignoring case and accents (BR-ACC-001) is a team proposal.

**Traceability:** FR-ACC-001 · BR-ACC-001, BR-ACC-002, BR-ACC-003, BR-XCT-010 · DEC-001, DEC-034, DEC-045 · SRC L22-60

### FR-ACC-002 — Account types

**Description:** Every account has exactly one of ten types, which decide which transactions it accepts and whether it may go negative.

**Actor:** user · **Trigger:** choosing the type while creating an account

**Preconditions**
- The account has no transactions (otherwise the type is locked, BR-ACC-008).

**Main flow**
1. The system offers the types a new account can have: general, cash, checking, credit card and savings. An account that has another type is also offered its own.
2. The user picks one; the system records it.

**Alternative and error flows**
- **A1 — Type change after transactions** (BR-ACC-008): see FR-ACC-009.

**Postconditions**
- The account's type determines its accepted transactions (BR-TRX-003) and balance bound (BR-ACC-004).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| type | enum | yes | general, cash, checking, credit card, savings, bonus, insurance, investment, loan, mortgage | — | BR-TRX-003 |

**Acceptance criteria**

- **AC-ACC-002-01 — Five types offered (DEC-172, DEC-310)**
  Given a user creating an account, and another one editing an investment account without transactions
  When they choose the type
  Then exactly these five types are offered to the first: general, cash, checking, credit card and savings; to the second, investment too. A loan or a mortgage is recorded as money borrowed from a bank (DEC-172)
- **AC-ACC-002-02 — Type limits income accounts (BR-TRX-003)**
  Given a credit card account "Visa" and a cash account "Wallet"
  When the user records an income
  Then "Wallet" is offered as account and "Visa" is not
- **AC-ACC-002-03 — Each type says what it is for (DEC-235)**
  Given a user creating an account
  When they choose each of the types in turn
  Then each one says what it is for in its own words; the credit card, that the bank lends the money and what is bought is a debt

**Edge cases**
- None beyond BR-TRX-003.

**Traceability:** FR-ACC-002 · BR-TRX-003 · DEC-011 · SRC L47

### FR-ACC-003 — Account color

**Description:** The user gives the account a color from a palette or a custom one.

**Actor:** user · **Trigger:** choosing the color while creating or editing an account

**Preconditions**
- None.

**Main flow**
1. The user picks a palette color or enters a custom color (including a hexadecimal code).
2. The system stores it as `#RRGGBB`.

**Alternative and error flows**
- **A1 — Invalid hexadecimal code**: the system rejects it and keeps the previous color.

**Postconditions**
- The account shows with that color wherever it appears.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| color | text | yes | `#` followed by 6 hexadecimal digits | — | — |

**Acceptance criteria**

- **AC-ACC-003-01 — Custom color by code**
  Given a user creating an account
  When they enter the color code #E7181E
  Then the account is saved with color #E7181E
- **AC-ACC-003-02 — Invalid code**
  Given a user creating an account
  When they enter #E7181
  Then the code is rejected

- **AC-ACC-003-03 — Black text on a light custom color (BR-XCT-016)**
  Given the user picks the custom color `#FFD966` (relative luminance 0.72), which is not in the palette
  When the account is shown on the home's accounts card
  Then its name and balance on that color are black
- **AC-ACC-003-04 — White text on a strong color (BR-XCT-016)**
  Given the user picks the custom color `#0065D2` (relative luminance 0.14)
  When the account is shown on the home's accounts card
  Then its name and balance on that color are white

- **AC-ACC-003-05 — Live preview with the color picker (BR-XCT-016)**
  Given the color picker shows `#FFB286` with the sample text in black
  When the user moves it to `#00943E`
  Then the sample text turns white at once, and saving stores only `#00943E`
- **AC-ACC-003-06 — Palette color with its chosen text color (BR-XCT-016)**
  Given the user picks yellow `#E7C100` from the neutral palette
  When the account is shown on the home's accounts card
  Then its name and balance on that color are white, as the palette defines
- **AC-ACC-003-07 — Color by its red, green and blue values**
  Given a user creating an account
  When they enter "231, 24, 30"
  Then the account is saved with color #E7181E; a value above 255 is rejected

**Edge cases**
- Lowercase codes (#e7181e) are accepted and stored in uppercase.

**Assumptions**
- The default palette is defined in the screens phase (UI-ACC-003).

**Traceability:** FR-ACC-003 · BR-XCT-016 · DEC-066, DEC-067, DEC-068, DEC-069 · SRC L36-45

### FR-ACC-004 — Minimum balance alert

**Description:** The user is told when what can be used of an account, or a credit card's available credit, drops to a threshold.

**Actor:** user (configuration), system (evaluation) · **Trigger:** enabling the alert; any balance change; money that goes in or out of a pocket

**Preconditions**
- The "accounts" notification type is on for delivery (BR-NOT-002).

**Main flow**
1. The user enables the alert and sets a threshold (default 0.00).
2. On every accepted balance change, and when money goes in or out of one of its pockets, the system evaluates the condition (BR-ACC-006).
3. When the alert is Armed and the condition becomes true, the system notifies the user and marks it Fired.
4. When the condition becomes false, the system marks it Armed again.

**Alternative and error flows**
- **A1 — Threshold out of bounds** (BR-ACC-006): the value is rejected.

**Postconditions**
- At most one notification per crossing.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| minimumAlertEnabled | boolean | yes | — | false | BR-ACC-006 |
| minimumAlertThreshold | money | if enabled | 0.00–999,999,999.99 | 0.00 | BR-ACC-006 |

**Acceptance criteria**

- **AC-ACC-004-01 — Alert fires on reaching the threshold (BR-ACC-006)**
  Given a checking account with balance 60,000.00 and a minimum alert at 50,000.00
  When an expense of 10,000.00 is recorded
  Then the balance is 50,000.00 and the user receives one minimum balance notification
- **AC-ACC-004-02 — No repeat while below (BR-ACC-006)**
  Given the account of AC-ACC-004-01 after its notification
  When another expense of 5,000.00 is recorded
  Then no new notification is sent
- **AC-ACC-004-03 — Re-armed after recovering (BR-ACC-006)**
  Given the account at 45,000.00 with the alert Fired
  When an income of 25,000.00 is recorded and then an expense of 20,000.00
  Then exactly one new notification is sent when the balance returns to 50,000.00
- **AC-ACC-004-04 — Credit card watches available credit (BR-ACC-006)**
  Given a credit card with credit limit 2,000,000.00, balance −1,550,000.00 and a minimum alert at 400,000.00
  When an expense of 100,000.00 is recorded on it
  Then available credit is 350,000.00 and the user receives one notification
- **AC-ACC-004-05 — Not on loans nor mortgages (BR-ACC-006, DEC-293)**
  Given a loan with a balance of −5,000.00
  When its data is edited, or an alert it had from before meets its condition
  Then no minimum balance alert is offered, kept nor notified
- **AC-ACC-004-06 — Default threshold (BR-ACC-006)**
  Given a user enabling the minimum alert on a savings account
  When they do not enter a threshold
  Then the threshold is 0.00
- **AC-ACC-004-07 — What the pockets hold does not count (BR-ACC-006, BR-ACC-032)**
  Given a savings account with 500,000.00 and a minimum alert at 100,000.00
  When the user puts 450,000.00 of them in a pocket
  Then they receive one notification, which says that 50,000.00 are left without its pockets; once the money is taken out, the alert can fire again

**Edge cases**
- Threshold changed to a value already crossed → state becomes Fired without notifying.
- Balance change made offline → evaluated after upload (section 5).
- Deleting the transaction that triggered the alert → re-evaluated; may re-arm.

**Assumptions**
- Firing once per crossing (BR-ACC-006) is a team proposal.

**Traceability:** FR-ACC-004 · BR-ACC-006 · DEC-004, DEC-045, DEC-293 · SRC L50-52

### FR-ACC-005 — Maximum balance alert

**Description:** The user is told when an account's balance reaches a chosen ceiling; the ceiling never blocks anything.

**Actor:** user (configuration), system (evaluation) · **Trigger:** enabling the alert; any balance change

**Preconditions**
- The "accounts" notification type is on for delivery.

**Main flow**
1. The user enables the alert and sets the threshold.
2. On every accepted balance change, the system evaluates balance ≥ threshold (BR-ACC-007).
3. When Armed and true, the system notifies and marks it Fired; when false again, Armed.

**Alternative and error flows**
- **A1 — No threshold** (BR-ACC-007): enabling without a threshold is rejected.

**Postconditions**
- The balance is never limited by the threshold.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| maximumAlertEnabled | boolean | yes | — | false | BR-ACC-007 |
| maximumAlertThreshold | money | if enabled | 0.01–999,999,999.99 | — | BR-ACC-007 |

**Acceptance criteria**

- **AC-ACC-005-01 — Alert fires on reaching the threshold (BR-ACC-007)**
  Given a savings account with balance 4,900,000.00 and a maximum alert at 5,000,000.00
  When an income of 100,000.00 is recorded
  Then the user receives one maximum balance notification
- **AC-ACC-005-02 — Threshold does not cap the balance (BR-ACC-007)**
  Given the account of AC-ACC-005-01 at 5,000,000.00
  When an income of 1,000,000.00 is recorded
  Then the income is accepted, the balance is 6,000,000.00 and no new notification is sent
- **AC-ACC-005-03 — Threshold required (BR-ACC-007)**
  Given a user enabling the maximum alert
  When they leave the threshold empty and save
  Then the account is not saved
- **AC-ACC-005-04 — Not on accounts that owe (BR-ACC-007, DEC-293)**
  Given a savings account being created with its maximum alert on
  When its type changes to credit card, loan or mortgage
  Then the maximum alert is no longer offered, its threshold is not asked for and it is not kept

**Edge cases**
- An app version from before DEC-293 sends the alert of a credit card, a loan or a mortgage → the account is saved without it.

**Assumptions**
- Threshold bounds and once-per-crossing are team proposals.

**Traceability:** FR-ACC-005 · BR-ACC-007 · DEC-004, DEC-293 · SRC L53

### FR-ACC-006 — Exclude an account from statistics

**Description:** An excluded account keeps working but disappears from every statistic.

**Actor:** user · **Trigger:** turning exclusion on or off

**Preconditions**
- None.

**Main flow**
1. The user turns exclusion on or off and confirms.
2. The system stores the setting; statistics, gauges and the overall balance recompute (BR-STA-001).

**Alternative and error flows**
- None.

**Postconditions**
- Statistics reflect the new setting for every period, past included.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| excludedFromStatistics | boolean | yes | — | false | BR-STA-001 |

**Acceptance criteria**

- **AC-ACC-006-01 — Excluded account leaves the overall balance (BR-STA-001)**
  Given accounts "Wallet" 100,000.00 COP and "Old savings" 900,000.00 COP, the latter excluded
  When the overall balance is computed
  Then it is 100,000.00 COP
- **AC-ACC-006-02 — Transfer to an excluded account is not an expense (BR-STA-002)**
  Given "Wallet" included and "Old savings" excluded
  When 50,000.00 is transferred from "Wallet" to "Old savings" in March
  Then March expenses do not include it and the balance trend shows "Wallet" 50,000.00 lower

**Edge cases**
- Excluding an account linked to a goal: the goal keeps counting its balance (goals are not statistics).
- Expenses on an excluded account do not count in budgets (BR-BUD-004).

**Traceability:** FR-ACC-006 · BR-STA-001, BR-STA-002 · DEC-035 · SRC L55-56

### FR-ACC-007 — List and search accounts

**Description:** The user sees every account and filters them by name while typing.

**Actor:** user · **Trigger:** opening the accounts list

**Preconditions**
- None.

**Main flow**
1. The system lists all accounts with type, name, currency, balance, what its pockets hold when there is something, and color, ordered by name.
2. The user types a query; results refresh with each keystroke (BR-XCT-012).

**Alternative and error flows**
- **A1 — No results**: the system states that no account matches.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | up to 100 characters | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-ACC-007-01 — Every fragment (BR-XCT-012)**
  Given accounts "Bank savings", "Wallet" and "Bank checking"
  When the user searches "ch bank"
  Then only "Bank checking" is listed
- **AC-ACC-007-02 — Case and accents ignored (BR-XCT-012)**
  Given an account "Ahórros"
  When the user searches "ahorros"
  Then "Ahórros" is listed
- **AC-ACC-007-03 — What is in pockets (BR-ACC-032)**
  Given "Savings" with 500,000.00, of which 200,000.00 are in its pockets, and "Wallet" without pockets
  When the accounts are listed
  Then "Savings" shows 500,000.00 and that 200,000.00 are in pockets, and "Wallet" only its balance

**Edge cases**
- Empty query → full list. A user with no accounts → empty state with the option to create one.

**Assumptions**
- Ordering by name is a team proposal.

**Traceability:** FR-ACC-007 · BR-XCT-012 · DEC-024 · SRC L13, L185, L278

### FR-ACC-008 — Account detail

**Description:** The user sees one account: identity, balance, a 30-day balance chart, its latest transactions and a way into its filtered history.

**Actor:** user · **Trigger:** opening an account

**Preconditions**
- The account exists.

**Main flow**
1. The system shows name, type and balance.
2. The system shows the end-of-day balance for each of the last 30 days (BR-ACC-017).
3. The system shows the account's 5 most recent non-deleted transactions.
4. The user asks for more; the system opens the history filtered by this account (BR-TRX-016).

**Alternative and error flows**
- **A1 — Account younger than 30 days**: days before creation are shown as having no balance.

**Postconditions**
- Returning from the history clears its account filter (BR-TRX-016).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| account | reference | yes | existing account of the user | — | — |

**Acceptance criteria**

- **AC-ACC-008-01 — Chart window (BR-ACC-017)**
  Given today is 2026-03-31 in the device time zone
  When the user opens an account created on 2026-01-01
  Then the chart has 31 daily points from 2026-03-01 to 2026-03-31, labelled 2026-03-01, 2026-03-11, 2026-03-21 and 2026-03-31
- **AC-ACC-008-02 — End-of-day balance (BR-ACC-017)**
  Given an account with balance 100,000.00 at the start of 2026-03-10, an expense of 30,000.00 at 09:00 and an income of 10,000.00 at 18:00 that day
  When the chart is shown
  Then the point for 2026-03-10 is 80,000.00
- **AC-ACC-008-03 — History filtered by the account (BR-TRX-016)**
  Given the detail of account "Wallet"
  When the user asks to see more transactions
  Then the history opens showing only "Wallet" transactions, and returning to the detail and opening the general history shows no account filter

**Edge cases**
- Fewer than 5 transactions → all shown. Deleted transactions never shown.
- Time zone change between days → days follow the current device time zone (BR-XCT-013).

**Assumptions**
- Daily points between the four labels (BR-ACC-017) are a team proposal.

**Traceability:** FR-ACC-008 · BR-ACC-017, BR-TRX-016 · SRC L18-20

### FR-ACC-009 — Edit an account

**Description:** The user changes an account's editable data; some fields lock once the account has transactions.

**Actor:** user · **Trigger:** editing an account

**Preconditions**
- The account exists.

**Main flow**
1. The user changes any of: name, description, color, alerts, exclusion, credit limit, interest rate, rate type, term; and, only while the account has no transactions, currency, type and initial balance.
2. The system validates (BR-ACC-001, BR-ACC-002, BR-ACC-010, BR-ACC-011, BR-ACC-008).
3. The system asks to confirm (BR-XCT-010); the user confirms; the system saves.
4. A changed rate, rate type or term applies to plans created from now on (BR-ACC-015); what a credit card already has in installments follows FR-ACC-041.

**Alternative and error flows**
- **A1 — Locked field** (BR-ACC-008): changing currency, type or initial balance on an account with transactions is rejected with the reason.
- **A2 — Credit limit below current debt**: a credit limit lower than the current debt is rejected (it would break BR-ACC-004).
- **A3 — Cancel** (BR-XCT-010): changes are discarded.

**Postconditions**
- Existing plans keep their rate, unless the user said that the new one is also for them (FR-ACC-041); alert states are re-evaluated with the new thresholds.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name, description, color, alerts | as FR-ACC-001 | — | as FR-ACC-001 | — | BR-ACC-001, BR-ACC-002 |
| currency, type, initialBalance | as FR-ACC-001 | — | only with no transactions | — | BR-ACC-008 |
| creditLimit | money | credit card | ≥ current debt, ≤ 999,999,999.99 | — | BR-ACC-010 |
| interestRate, rateType, termMonths | as FR-ACC-011/012 | — | — | — | BR-ACC-010, BR-ACC-011, BR-ACC-015 |

**Acceptance criteria**

- **AC-ACC-009-01 — Rename (BR-ACC-001)**
  Given accounts "Wallet" and "Savings"
  When the user renames "Wallet" to "SAVINGS"
  Then the change is rejected as a duplicate name
- **AC-ACC-009-02 — Currency locked after the first transaction (BR-ACC-008)**
  Given a COP account with one income
  When the user changes its currency to USD
  Then the change is rejected and the currency stays COP
- **AC-ACC-009-03 — Initial balance editable before transactions (BR-ACC-008)**
  Given an account with initial balance 0.00 and no transactions
  When the user changes the initial balance to 250,000.00 and confirms
  Then the balance is 250,000.00
- **AC-ACC-009-04 — Rate change spares existing plans (BR-ACC-015)**
  Given a credit card at NAMV 24% with a 3-installment plan created at monthly rate 2%
  When the user changes the rate to NAMV 30% and then records a purchase of 600,000.00 in 2 installments
  Then the existing plan keeps 2% and the new plan uses 2.5%
- **AC-ACC-009-05 — Description can be emptied (BR-ACC-002, DEC-167)**
  Given an account with the description "Emergency fund"
  When the user empties its description and saves
  Then the account keeps no description
- **AC-ACC-009-06 — Cancel edit (BR-XCT-010)**
  Given a user who changed the color
  When they cancel and confirm the cancellation
  Then the account keeps its previous color

**Edge cases**
- Changing the type of an empty account to credit card requires the credit card data at the same time.
- Disabling exclusion recomputes past statistics.

**Assumptions**
- Locking type and initial balance (BR-ACC-008) is a team proposal.

**Traceability:** FR-ACC-009 · BR-ACC-001, BR-ACC-002, BR-ACC-008, BR-ACC-015, BR-XCT-010 · DEC-020, DEC-046, DEC-300 · SRC L278

### FR-ACC-010 — Delete an account

**Description:** The user deletes an account that nothing references.

**Actor:** user · **Trigger:** deleting an account

**Preconditions**
- None.

**Main flow**
1. The user asks to delete the account.
2. The system checks references (BR-ACC-009).
3. The system asks to confirm (BR-XCT-010); the user confirms; the system deletes the account.

**Alternative and error flows**
- **A1 — Account in use** (BR-ACC-009): the system refuses and names what references it (transactions, planned payments, budgets, goals, debts).

**Postconditions**
- The account no longer exists; the home selection is updated (BR-HOM-001).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| account | reference | yes | — | — | BR-ACC-009 |

**Acceptance criteria**

- **AC-ACC-010-01 — Delete an unused account**
  Given an account "Test" with no references
  When the user deletes it and confirms
  Then "Test" no longer exists
- **AC-ACC-010-02 — Account with a deleted transaction (BR-ACC-009)**
  Given an account whose only transaction was deleted
  When the user tries to delete the account
  Then deletion is refused, naming one transaction
- **AC-ACC-010-03 — Account linked to a goal (BR-ACC-009)**
  Given a savings account linked to the goal "Trip"
  When the user tries to delete the account
  Then deletion is refused, naming the goal "Trip"
- **AC-ACC-010-04 — Cancel deletion (BR-XCT-010)**
  Given an unused account
  When the user asks to delete it and does not confirm
  Then the account still exists

**Edge cases**
- Pending offline transactions on the account count as references.

**Traceability:** FR-ACC-010 · BR-ACC-009, BR-XCT-010 · DEC-020 · SRC L278

### FR-ACC-011 — Credit card data

**Description:** A credit card account records its credit limit, interest rate and rate type, with a hint to check them with the bank.

**Actor:** user · **Trigger:** creating or editing a credit card account

**Preconditions**
- The account type is credit card.

**Main flow**
1. The system asks for credit limit, interest rate and rate type, with the help text "If you are not sure, check these values with your bank".
2. The user enters them; the system validates (BR-ACC-010) and converts the rate to monthly (BR-ACC-012) for future plans.

**Alternative and error flows**
- **A1 — Missing or out-of-range value** (BR-ACC-010): the account is not saved.

**Postconditions**
- Available credit = credit limit + balance.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| creditLimit | money | yes | 0.01–999,999,999.99 | — | BR-ACC-010 |
| interestRate | percentage | yes | 0–100, up to four decimals | — | BR-ACC-010 |
| rateType | enum | yes | EA, MV, NAMV | — | BR-ACC-010, BR-ACC-012 |

**Acceptance criteria**

- **AC-ACC-011-01 — Credit card saved with its data (BR-ACC-010, BR-ACC-012)**
  Given a user creating a credit card account
  When they enter credit limit 3,000,000.00, rate 26.82 and rate type EA
  Then the account is saved and its monthly rate is 1.9997% (rounded to four decimals)
- **AC-ACC-011-02 — Credit limit required (BR-ACC-010)**
  Given a user creating a credit card account
  When they leave the credit limit empty
  Then the account is not saved
- **AC-ACC-011-03 — Rate out of range (BR-ACC-010)**
  Given a user creating a credit card account
  When they enter a rate of 100.01
  Then the value is rejected
- **AC-ACC-011-04 — Help text shown (FR-XCT-008)**
  Given a user entering a credit card's rate
  When they look at the rate field
  Then a help text tells them to check the rate and rate type with their bank
- **AC-ACC-011-05 — The rate as the bank publishes it (BR-ACC-010, BR-ACC-012)**
  Given a new credit card whose rate type is MV
  When the user writes 2.1594, or 2,1594
  Then it is saved with its four decimals and 29.22 % EA is shown as its equivalent; 2.15941 is rejected

**Edge cases**
- Rate 0.00 → plans without interest.

**Assumptions**
- Numeric bounds (BR-ACC-010) are team proposals.

**Traceability:** FR-ACC-011 · BR-ACC-010, BR-ACC-012 · DEC-018, DEC-033, DEC-044 · SRC L192, L212

### FR-ACC-012 — Loan and mortgage data

**Description:** A loan or mortgage account records interest rate, rate type and term.

**Actor:** user · **Trigger:** creating or editing a loan or mortgage account

**Preconditions**
- The account type is loan or mortgage.

**Main flow**
1. The system asks for interest rate, rate type and term in months.
2. The user enters them; the system validates (BR-ACC-011) and converts the rate (BR-ACC-012).

**Alternative and error flows**
- **A1 — Missing or out-of-range value** (BR-ACC-011): the account is not saved.

**Postconditions**
- The data is used to generate plans (FR-ACC-015).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| interestRate | percentage | yes | 0.00–100.00 | — | BR-ACC-011 |
| rateType | enum | yes | EA, MV, NAMV | — | BR-ACC-011, BR-ACC-012 |
| termMonths | integer | yes | 1–480 | — | BR-ACC-011 |

**Acceptance criteria**

- **AC-ACC-012-01 — Mortgage saved (BR-ACC-011)**
  Given a user creating a mortgage account
  When they enter rate 12.00, rate type NAMV and term 240
  Then the account is saved with monthly rate 1.00% (BR-ACC-012)
- **AC-ACC-012-02 — Term out of range (BR-ACC-011)**
  Given a user creating a loan account
  When they enter a term of 481 months
  Then the value is rejected
- **AC-ACC-012-03 — MV is already monthly (BR-ACC-012)**
  Given a loan with rate 1.50 and rate type MV
  When its monthly rate is computed
  Then it is 1.50%

**Edge cases**
- Term 1 → a single installment of principal plus one month of interest.

**Assumptions**
- Numeric bounds (BR-ACC-011) are team proposals.

**Traceability:** FR-ACC-012 · BR-ACC-011, BR-ACC-012 · DEC-046

### FR-ACC-013 — Overall balance

**Description:** The overall balance adds every included account's balance in local currency.

**Actor:** system · **Trigger:** any balance change, rate refresh or setting change

**Preconditions**
- None.

**Main flow**
1. The system takes every account not excluded from statistics (BR-STA-001).
2. It converts each balance to the local currency with the latest rate (BR-CUR-006).
3. It adds them, negative balances of debt-type accounts included.

**Alternative and error flows**
- **A1 — No rate available offline**: the last stored rate is used (BR-CUR-005).

**Postconditions**
- The value is available to home, gauges and statistics.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-001, BR-CUR-006 |

**Acceptance criteria**

- **AC-ACC-013-01 — Sum with conversion and debt (BR-STA-001)**
  Given local currency COP; "Wallet" 1,000,000.00 COP; "Dollars" 100.00 USD with latest rate 4,000.00; "Visa" −300,000.00 COP; "Old" 500,000.00 COP excluded
  When the overall balance is computed
  Then it is 1,100,000.00 COP
- **AC-ACC-013-02 — Rate of today for balances (BR-CUR-006)**
  Given "Dollars" 100.00 USD bought when the rate was 4,000.00 and today's rate is 4,500.00
  When the overall balance is computed today
  Then "Dollars" contributes 450,000.00 COP

**Edge cases**
- The total can exceed 999,999,999.99 (BR-TRX-001 limits single amounts only).

**Traceability:** FR-ACC-013 · BR-STA-001, BR-CUR-006 · DEC-047 · SRC L130

### FR-ACC-014 — Installment plan for credit card purchases and cash advances

**Description:** A credit card expense or cash advance with more than one installment, or with one that has interest, produces a plan, charged as the card does, whose installments become planned payments.

**Actor:** system · **Trigger:** a purchase or cash advance with installments > 1 or with interest is accepted (FR-TRX-028, FR-TRX-029)

**Preconditions**
- The card has a rate and rate type (FR-ACC-011).

**Main flow**
1. The system takes P (amount), n (installments) and the card's monthly rate i (BR-ACC-012) at that moment.
2. It computes the installments as the card charges (BR-ACC-037): the same every month, or going down (BR-ACC-013).
3. It sets due dates one month apart, the first one month after the transaction.
4. It creates one planned payment occurrence per installment (FR-PLN-005), marked as an installment (BR-PLN-011).
5. When an installment is confirmed, the system records the principal as a transfer from the chosen paying account to the card, and the interest as an expense in "Loans, interest" (BR-ACC-016).

**Alternative and error flows**
- **A1 — One installment** (BR-ACC-013, BR-TRX-032): no plan and no interest, except in a cash advance and in a purchase the user says has interest: a plan of one installment.
- **A2 — Origin deleted** (section 3): the plan is cancelled.

**Postconditions**
- The plan is Active and its installments are pending.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | BR-TRX-001 | — | BR-TRX-001 |
| installments | integer | yes | 1–60 | 1 | BR-TRX-022 |

**Acceptance criteria**

- **AC-ACC-014-01 — Installments that go down (BR-ACC-013)**
  Given a credit card at NAMV 24% (monthly 2%) whose installments go down
  When a purchase of 1,200,000.00 in 3 installments is recorded on 2026-01-15
  Then installments are 424,000.00 (400,000.00 + 24,000.00) due 2026-02-15, 416,000.00 (400,000.00 + 16,000.00) due 2026-03-15 and 408,000.00 (400,000.00 + 8,000.00) due 2026-04-15
- **AC-ACC-014-02 — Rounding absorbed by the last installment (BR-ACC-013)**
  Given a credit card at monthly 2% whose installments go down
  When a purchase of 100,000.00 in 3 installments is recorded
  Then principals are 33,333.33, 33,333.33 and 33,333.34 and interests 2,000.00, 1,333.33 and 666.67
- **AC-ACC-014-03 — Single installment without interest (BR-ACC-013)**
  Given a credit card at monthly 2%
  When a purchase of 1,200,000.00 in 1 installment is recorded
  Then no plan is created and no interest is ever charged for it
- **AC-ACC-014-04 — EA converted to monthly (BR-ACC-012)**
  Given a credit card at EA 26.82%
  When a purchase of 1,000,000.00 in 2 installments is recorded
  Then the first installment's interest is 19,997.20 (1,000,000.00 × 1.999720%)
- **AC-ACC-014-05 — Plan keeps its rate (BR-ACC-015)**
  Given the plan of AC-ACC-014-01
  When the card's rate changes to NAMV 30%
  Then the remaining installments are still 416,000.00 and 408,000.00
- **AC-ACC-014-06 — Confirming an installment (BR-ACC-016)**
  Given the first installment of AC-ACC-014-01 is due and "Checking" has 1,000,000.00
  When the user confirms it paying from "Checking"
  Then a transfer of 400,000.00 from "Checking" to the card and an expense of 24,000.00 in "Loans, interest" are recorded, "Checking" ends at 576,000.00 and the card's debt drops by 400,000.00
- **AC-ACC-014-07 — Purchase counted once (BR-ACC-016)**
  Given the purchase of AC-ACC-014-01 recorded in January and all installments confirmed by April
  When expenses from January to April are added up
  Then they total 1,248,000.00: the 1,200,000.00 purchase in January plus 48,000.00 of interest, and no principal transfer counts as expense
- **AC-ACC-014-08 — Planned payment named after the purchase (BR-PLN-014)**
  Given the card "Visa" and a purchase in 3 installments with the note "Laptop"
  When the plan is generated
  Then its planned payment is named "Visa · Laptop", its amount is that of its first installment and its payment method is bank transfer
- **AC-ACC-014-09 — Category when there is no note, cut to 30 characters (BR-PLN-014)**
  Given the card "Visa Platinum Banco" and a purchase in 3 installments without a note in the category "Restaurant, fast food"
  When the plan is generated
  Then its planned payment is named "Visa Platinum Banco · Restaura" (30 characters)
- **AC-ACC-014-10 — Automatic name follows the language until edited (BR-PLN-014)**
  Given the card "Visa" and a purchase in 3 installments without a note in the default category "Groceries", with language English
  When the user changes the language to Spanish
  Then its planned payment is named "Visa · Comestibles"; a planned payment whose name the user edited keeps its name
- **AC-ACC-014-11 — The same every month (BR-ACC-013)**
  Given a credit card at monthly 2% that never said how it charges
  When a purchase of 600,000.00 in 6 installments is recorded
  Then the first five are 107,115.49 and the last one 107,115.46; the first repays 95,115.49 and has 12,000.00 of interest, and the interest adds up to 42,692.91
- **AC-ACC-014-12 — First payment without interest (BR-ACC-013)**
  Given that card, which charges the first payment of a purchase without interest
  When the same purchase is recorded
  Then the first one is 95,115.49, without interest, the second one 119,115.49, with 22,097.69 of interest, and the others and the interest in total are those of AC-ACC-014-11
- **AC-ACC-014-13 — A cash advance pays from the first (BR-ACC-013)**
  Given that same card, at monthly 2.5% for cash advances
  When a cash advance of 400,000.00 in 36 installments is recorded
  Then its installments are 16,980.63 and the first one already has 10,000.00 of interest

**Edge cases**
- Purchase on the 31st → due dates on the last day of shorter months (BR-WAR-002 convention is reused).
- Paying account with insufficient funds at confirmation → the confirmation is rejected (BR-PLN-007).
- Cash advance: the origin is a transfer from the card; the same plan rules apply.

**Assumptions**
- First due date one month after the purchase, and choosing the paying account at confirmation (BR-ACC-013, BR-ACC-016), are team proposals.

**Traceability:** FR-ACC-014 · BR-ACC-012, BR-ACC-013, BR-ACC-015, BR-ACC-016 · DEC-044, DEC-046 · SRC L192

### FR-ACC-015 — Installment plan for loans and mortgages

**Description:** A loan or mortgage debt produces a fixed-installment plan from the account's rate, rate type and term.

**Actor:** system · **Trigger:** a loan or mortgage account is created with a debt, or money is borrowed into it (FR-DBT-003)

**Preconditions**
- The account has rate, rate type and term (FR-ACC-012).

**Main flow**
1. The system takes P (debt), n (term) and i (BR-ACC-012).
2. It computes the fixed installment and, for each one, interest on the outstanding balance and principal as the difference (BR-ACC-014).
3. It sets due dates monthly from one month after the start and creates one planned payment occurrence per installment.
4. Confirmation records principal and interest as in BR-ACC-016.

**Alternative and error flows**
- **A1 — Zero rate** (BR-ACC-014): installments are P ÷ n.

**Postconditions**
- The plan is Active.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| debt | money | yes | > 0 | — | BR-ACC-014 |

**Acceptance criteria**

- **AC-ACC-015-01 — Fixed installment (BR-ACC-014)**
  Given a loan at MV 1% with term 12
  When it is created with a debt of 10,000,000.00
  Then every installment is 888,487.89 except the last, 888,487.85; the first splits into 100,000.00 interest and 788,487.89 principal
- **AC-ACC-015-02 — Zero rate (BR-ACC-014)**
  Given a loan at 0% with term 12
  When it is created with a debt of 10,000,000.00
  Then installments are 833,333.33, with the last 833,333.37
- **AC-ACC-015-03 — NAMV converted (BR-ACC-012)**
  Given a mortgage at NAMV 12% with term 240
  When its plan is generated
  Then the monthly rate used is 1.00%
- **AC-ACC-015-04 — Recording an installment (BR-ACC-016)**
  Given the first installment of AC-ACC-015-01 due and "Checking" with 2,000,000.00
  When the user confirms it paying from "Checking"
  Then a transfer of 788,487.89 to the loan and an expense of 100,000.00 in "Loans, interest" are recorded
- **AC-ACC-015-05 — Planned payment named after the account (BR-PLN-014)**
  Given the loan "Car loan" created with a debt
  When its plan is generated
  Then its planned payment is named "Car loan"

**Edge cases**
- Borrowing more on a loan that already has an active plan creates a second plan for the new amount.
- Very long terms (480 months) generate 480 occurrences; they are created lazily or all at once — a technical choice for phase 4.

**Assumptions**
- First due date and rounding treatment (BR-ACC-014) are team proposals.

**Traceability:** FR-ACC-015 · BR-ACC-012, BR-ACC-014, BR-ACC-016 · DEC-046

### FR-ACC-016 — Share an account as a joint account

**Description:** Joint accounts (DEC-104): several users record transactions in one account.

**Actor:** owner · **Trigger:** sharing an account

**Preconditions**
- Connectivity; the account is not a debt account (BR-ACC-018).

**Main flow**
1. The owner chooses to share the account; the system warns that members will see its whole history; the owner confirms.
2. The owner invites friends (FR-SHR-001); each one who accepts becomes a member.

**Alternative and error flows**
- **A1 — Debt account**: sharing is not offered.
- **A2 — Account shared with a group**: it cannot become joint until it stops being shared with the group (BR-ACC-018).

**Postconditions**
- Members see the account, its balance and its whole history.

**Acceptance criteria**

- **AC-ACC-016-01 — Share an existing account (BR-ACC-025)**
  Given Ana's savings account "House" with 12 transactions
  When she shares it, accepts the history warning and Luis accepts her invitation
  Then Luis sees "House" with its balance and its 12 transactions
- **AC-ACC-016-02 — Debt accounts excluded (BR-ACC-018)**
  Given Ana's credit card "Visa"
  When she looks for sharing it
  Then it is not offered
- **AC-ACC-016-04 — Every other type can be joint (BR-ACC-018)**
  Given Ana's investment account "Fund" and her mortgage "Flat"
  When she looks for sharing them
  Then "Fund" can be shared and "Flat" cannot
- **AC-ACC-016-03 — Never with a group (BR-ACC-018)**
  Given the joint account "House"
  When Ana shares accounts with her group "Family"
  Then "House" is not offered

**Traceability:** FR-ACC-016 · BR-ACC-018, BR-ACC-025, BR-SHR-001 to BR-SHR-003 · DEC-104, DEC-122

### FR-ACC-017 — Record transactions in a joint account

**Actor:** member · **Trigger:** recording a transaction in a joint account

**Preconditions**
- Connectivity (BR-ACC-020).

**Main flow**
1. A member transfers money from one of their accounts into the joint account, or records an income in it; it goes straight to the server, not to the outbox.
2. The device shows it as saved only when the server confirms it; the other members are notified (FR-NOT-006).
3. An expense or a transfer out is recorded the same way; it adds an entry to the account's activity (FR-SHR-007) and notifies the other members (BR-ACC-019). Nobody approves it.

**Alternative and error flows**
- **A1 — Offline**: recording is refused with a notice; the account shows its last copy.
- **A2 — Another member recorded first**: rejected with a clear message; the device refreshes the account.

**Acceptance criteria**

- **AC-ACC-017-01 — Transfer in, confirmed by the server (BR-ACC-020)**
  Given Ana's "Wallet" with 300,000.00 and the joint account "House" with 0.00
  When she transfers 100,000.00 into "House" and the server confirms
  Then "House" shows 100,000.00 for Ana and Luis, "Wallet" 200,000.00, and the transfer's author is Ana
- **AC-ACC-017-02 — Offline (BR-ACC-020)**
  Given Ana has no connection
  When she tries to record a transfer into "House"
  Then nothing is recorded or queued and she is told a connection is needed; "House" still shows its last balance
- **AC-ACC-017-03 — Someone recorded first (BR-ACC-020)**
  Given Ana's device last saw "House" before Luis's latest transfer
  When Ana's transfer reaches the server after Luis's
  Then if it breaks the latest-transaction or balance rule it is rejected with a clear message and her device refreshes "House"; otherwise it is recorded after Luis's
- **Withdrawn: AC-ACC-017-04** — An expense needs approval (DEC-117: outflows are not approved)
- **AC-ACC-017-05 — Not through the outbox (BR-ACC-020)**
  Given Ana records a transfer into "House" online
  When the server answers
  Then her outbox never held it
- **AC-ACC-017-06 — Outflow recorded directly (BR-ACC-019)**
  Given the joint account "House" of Ana, Luis and Marta with 500,000.00
  When Ana records an expense of 120,000.00 from it
  Then it is recorded at once with author Ana, the balance is 380,000.00, the activity shows "Ana spent 120,000.00 from House", and Luis and Marta are notified
- **AC-ACC-017-07 — Incomes (BR-ACC-019)**
  Given the joint account "House" of Ana and Luis
  When Luis records an income of 50,000.00 in it
  Then its balance grows, it is an income of Luis and part of his contribution, and Ana is told; without a connection it is refused
- **AC-ACC-017-08 — Outflow without balance (BR-ACC-004)**
  Given "House" with 100,000.00
  When Luis records a transfer out of 150,000.00
  Then it is refused and nothing is posted or notified

**Traceability:** FR-ACC-017 · BR-ACC-019, BR-ACC-020, BR-ACC-021, BR-ACC-004 · DEC-104, DEC-105, DEC-117, DEC-254

### FR-ACC-018 — Edit or delete a joint account transaction

**Actor:** author · **Trigger:** editing or deleting

**Preconditions**
- Connectivity.

**Main flow**
1. Only the author is offered the change, under the latest-transaction rule (BR-TRX-009).

**Acceptance criteria**

- **AC-ACC-018-01 — Only the author (BR-ACC-021)**
  Given Luis's transfer into "House"
  When Ana looks at it
  Then she cannot edit or delete it
- **AC-ACC-018-02 — Latest transaction (BR-TRX-009)**
  Given Ana's transfer into "House" followed by Luis's
  When Ana edits the amount of hers
  Then it is refused; she can still change its note

**Traceability:** FR-ACC-018 · BR-ACC-021, BR-TRX-009 · DEC-104, DEC-117

### FR-ACC-019 — A joint account in each member's views

**Actor:** system · **Trigger:** showing accounts, totals, statistics and budgets

**Main flow**
1. The joint account is listed for every member and counted in every member's total (BR-ACC-023).
2. Each member's spending statistics and budgets count only the transactions they recorded.

**Acceptance criteria**

- **AC-ACC-019-01 — In every total (BR-ACC-023)**
  Given Ana's "Wallet" with 100,000.00 and the joint account "House" with 400,000.00 shared with Luis, whose "Bank" has 50,000.00
  When each looks at the total balance
  Then Ana sees 500,000.00 and Luis 450,000.00
- **AC-ACC-019-02 — Only own transactions in statistics and budgets (BR-ACC-023)**
  Given in March Ana's expense of 80,000.00 "Groceries" from "House" and Luis's of 30,000.00 "Groceries" from "House"
  When each looks at March spending by category and at their "Food" budget
  Then Ana counts 80,000.00 and Luis 30,000.00
- **AC-ACC-019-03 — Category read-only for others (BR-ACC-021)**
  Given Ana's expense from "House" in her custom category "Market" with her tag "Weekly"
  When Luis looks at it
  Then he sees "Market" with its icon and color, cannot change it, and does not see the tag

**Traceability:** FR-ACC-019 · BR-ACC-021, BR-ACC-023 · DEC-104

### FR-ACC-020 — Balance alerts of a joint account

**Actor:** member · **Trigger:** setting alerts

**Main flow**
1. Each member sets their own minimum and maximum alerts (BR-ACC-006, BR-ACC-007).

**Acceptance criteria**

- **AC-ACC-020-01 — Per member (BR-ACC-006)**
  Given on "House" Ana set a minimum of 100,000.00 and Luis none
  When the balance drops to 90,000.00
  Then only Ana gets the alert

**Traceability:** FR-ACC-020 · BR-ACC-006, BR-ACC-007 · DEC-104

### FR-ACC-021 — Manage a joint account

**Actor:** owner, member · **Trigger:** editing, removing, leaving

**Main flow**
1. The owner edits the account's fields (BR-ACC-008 still applies) and removes members; a member leaves (FR-SHR-003).
2. The owner deletes it only while nothing references it (BR-ACC-009); every member is told. Otherwise the owner can leave it.

**Acceptance criteria**

- **AC-ACC-021-01 — Only the owner edits (BR-SHR-001)**
  Given the joint account "House" owned by Ana
  When Luis looks for editing its name
  Then it is not offered
- **AC-ACC-021-02 — Owner leaves (BR-SHR-004)**
  Given "House" owned by Ana with Luis (oldest) and Marta
  When Ana leaves
  Then Luis owns "House" and Ana no longer sees it
- **AC-ACC-021-03 — Not deleted with transactions (BR-ACC-009)**
  Given "House" owned by Ana with transactions of Ana and Luis
  When Ana tries to delete it
  Then it is refused, and leaving it is offered
- **AC-ACC-021-04 — Deleted when unused (BR-ACC-009)**
  Given "Trip" owned by Ana, shared with Luis, without transactions or references
  When Ana deletes it after confirming
  Then it disappears for both and Luis is told
- **AC-ACC-021-05 — Not left with planned payments (BR-ACC-026)**
  Given Luis's planned payment "Gas" on "House" with a pending occurrence
  When Luis tries to leave "House"
  Then it is refused, telling him he has 1 planned payment on it
- **AC-ACC-021-06 — A removed member's planned payments end (BR-ACC-026)**
  Given Luis's one-off payment "Gas" pending on "House" and his monthly "Rent" on "House" with one confirmed occurrence
  When Ana removes Luis
  Then "Gas" is deleted, "Rent" ends on its last confirmed date without pending occurrences, and Luis no longer sees "House"
- **AC-ACC-021-07 — The account received keeps a unique name (BR-ACC-026)**
  Given Ana's joint account "House" in COP, and Luis, its only other member, with his own account "House" and only USD
  When Ana leaves "House"
  Then Luis owns "House (2)" and COP is among his currencies
- **AC-ACC-021-08 — A shared fixed expense does not stop the owner (BR-ACC-026)**
  Given Ana owns "House" with the shared fixed expense "Rent" pending for April and no planned payment of her own on it
  When Ana leaves "House"
  Then she leaves, and "Rent" passes to Luis (AC-PLN-009-12)

**Traceability:** FR-ACC-021 · BR-SHR-001, BR-SHR-004, BR-ACC-009, BR-ACC-026 · DEC-104, DEC-123, DEC-137, DEC-148

### FR-ACC-022 — Cards

**Description:** The user registers a debit card with the account it spends from, changes its name or its account, or deletes it. A credit card is created with its own record (FR-ACC-001) and can have the account it is paid from.

**Actor:** user · **Trigger:** adding a card from the list of accounts, while creating an account, or from an expense or a planned payment of the account; editing a card

**Preconditions**
- For a debit card, the user has a savings, checking or general account, their own or joint, that is not disabled.

**Main flow**
1. The system explains that the card has no money of its own and asks which account it spends from.
2. The user chooses one of their savings, checking or general accounts, enters the name of the card and, if it has one, its handling fee (FR-ACC-025).
3. The system validates the card (BR-ACC-027) and asks the user to confirm (BR-XCT-010).
4. The user confirms; the card is saved and nothing of the account changes.

**Alternative and error flows**
- **A1 — There is no savings, checking or general account:** at step 1 the system says that one is needed and offers creating it; no card can be saved until it exists. Created from the form of a new account, both are saved together (FR-ACC-001).
- **A2 — From an expense:** the account is the one of the expense, and the payment method becomes "debit card" once the card is saved.
- **A3 — Without account, without a name or too long** (BR-ACC-027): the card is not saved.
- **A4 — Cancel** (BR-XCT-010): nothing is saved and what was typed stays.
- **A5 — Another account:** the card spends from the new one from then on, and its handling fee is charged there (BR-ACC-030).
- **A6 — Deleting it:** the card goes with its handling fee; the transactions stay as recorded.
- **A7 — A credit card:** the user chooses the account it is paid from, or none.

**Postconditions**
- The account offers "debit card" for the expenses of whoever has a card on it (BR-TRX-028).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| account | reference | debit: yes; credit: no | savings, checking or general account, enabled | the one of the expense, or the only one available | BR-ACC-027 |
| name | text | debit: yes | 1–30 characters | — | BR-ACC-027 |

**Acceptance criteria**

- **AC-ACC-022-01 — Registered, changed, moved and deleted (BR-ACC-027)**
  Given the savings account "Bank" with 500,000.00, the checking account "Payroll" and an expense of 20,000.00 paid with the debit card "Visa debit" of "Bank"
  When the user renames the card "Mastercard debit", moves it to "Payroll" and deletes it, confirming each time
  Then each change reaches their other devices, the balance of "Bank" stays at 480,000.00 and the expense keeps its payment method
- **AC-ACC-022-02 — Only savings, checking and general accounts (BR-ACC-027, DEC-310)**
  Given a new account of each type
  When the user looks for its debit card
  Then only the savings, the checking and the general accounts offer it, and it is not created with an account changed to another type
- **AC-ACC-022-03 — Name bounds (BR-ACC-027)**
  Given a user registering a debit card of "Bank"
  When its name is empty, only spaces or 31 characters long
  Then the card is not saved; with 1 to 30 characters it is, without the spaces around it
- **AC-ACC-022-04 — Creating its account first (A1)**
  Given a user without savings, checking or general accounts who adds the debit card "Visa debit"
  When they ask for a new savings account, complete "Bank" and confirm
  Then "Bank" exists and "Visa debit" spends from it; before that there was no way to save the card
- **AC-ACC-022-05 — Apart from the accounts (FR-ACC-007)**
  Given "Bank" with the debit card "Visa debit", and the credit card "Gold"
  When the user looks at their accounts or searches "visa"
  Then the cards are listed apart from the accounts, "Visa debit" with the name of its account, and the search finds it
- **AC-ACC-022-06 — A debit card always has its account (BR-ACC-027)**
  Given the debit card "Visa debit" of the savings account "Bank"
  When the user saves a debit card without an account or on a cash account, takes the account away from "Visa debit", or changes "Bank" to the type cash
  Then nothing is saved in any of the cases
- **AC-ACC-022-07 — A credit card may have none (BR-ACC-027)**
  Given a credit card without account
  When the user links it to "Bank" and later deletes "Bank"
  Then the card had "Bank" as the account it is paid from, and stays, without account
- **AC-ACC-022-08 — An account shows its cards (DEC-310)**
  Given "Bank" with the debit card "Visa debit", the credit card "Gold", paid from "Bank" and owing 300,000.00, and the credit card "Black", paid from no account
  When the user consults "Bank"
  Then "Visa debit" and "Gold", with the 300,000.00 it owes, are among its cards, each leading to its own detail, and "Black" is not

**Edge cases**
- In a joint account each person registers their own cards; the others do not see them.
- Two cards can have the same name: a debit card is always seen with its account.

**Traceability:** FR-ACC-022 · BR-ACC-027, BR-TRX-028, BR-XCT-010 · DEC-195, DEC-235, DEC-247, DEC-310 · SRC L117

### FR-ACC-023 — What a credit card owes and its payment

**Description:** Each credit card says what it owes, how much of it goes by installments, and what does not. It is paid whole (FR-ACC-042), with the amount and the account proposed.

**Actor:** user · **Trigger:** consulting a credit card account; asking to pay it

**Preconditions**
- The account is a credit card that owes something.

**Main flow**
1. The system shows what the card owes and, when it has pending installments, their principal and the rest apart (BR-ACC-028).
2. The user asks to pay it.
3. The system proposes its minimum payment (BR-ACC-038), from the account that paid it last (BR-ACC-028), and says that it is not a new expense.
4. The user changes what they need and confirms; the payment is recorded (FR-ACC-042).

**Alternative and error flows**
- **A1 — Everything in installments:** the minimum payment is that of its installments, which can also be paid one by one from the planned payments (FR-PLN-005).
- **A2 — The account that paid last is in another currency:** it is proposed, and what leaves it is converted (BR-PLN-010).
- **A3 — Without an account to propose:** the user chooses or creates it (FR-TRX-003).
- **A4 — Not enough balance** (BR-ACC-004): the payment is not recorded.

**Postconditions**
- The card owes less; income, expenses and budgets change only by the interest (BR-STA-002).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| account | reference | yes | an enabled account that is not a debt account | the one of BR-ACC-028 | BR-TRX-003 |
| amount | money | yes | 0.01–999,999,999.00 | the minimum payment | BR-TRX-001 |

**Acceptance criteria**

- **AC-ACC-023-01 — What it owes (BR-ACC-028)**
  Given "Visa" with a purchase of 400,000.00 in 4 installments and another of 200,000.00 in one
  When the user looks at "Visa"
  Then it owes 600,000.00: 400,000.00 in installments and 200,000.00 without them
- **AC-ACC-023-02 — Paying is not an expense (BR-STA-002)**
  Given "Checking" with 1,000,000.00 and a purchase of 600,000.00 with "Visa" this month
  When the user pays "Visa" with what is proposed
  Then "Checking" has 400,000.00, "Visa" owes nothing and the expenses of the month are still 600,000.00
- **AC-ACC-023-03 — The account that paid it last (BR-ACC-028)**
  Given "Checking" with 5,000,000.00, "Savings" with 300,000.00 and "Visa", which was last paid from "Savings"
  When the user pays "Visa", or confirms one of its installments
  Then "Savings" is proposed while it has enough, and "Checking" when it does not
- **AC-ACC-023-04 — The first time and other currencies (BR-ACC-028)**
  Given a card in COP that was never paid
  When the user pays it
  Then the first account in COP that has enough is proposed; and once it was paid from an account in USD, that one is proposed
- **AC-ACC-023-05 — Only installments, and nothing to pay (A1)**
  Given "Visa" with a single purchase, in 4 installments, and "MasterCard" without purchases
  When the user looks at them
  Then "Visa" asks for its first installment, and "MasterCard" owes nothing and has no payment

**Edge cases**
- A card that got a transfer beyond what it owes without installments owes less than their principal: the transfer does not change them, and covers what it asks for next (BR-ACC-038). Paying the card (FR-ACC-042) or paying them ahead (FR-ACC-024) does change them.
- A card created with a debt from before: that debt has no installments, so all of it is to pay.

**Traceability:** FR-ACC-023 · BR-ACC-016, BR-ACC-028, BR-ACC-038, BR-STA-002, BR-TRX-003 · DEC-236, DEC-296, DEC-301 · SRC L192-193

### FR-ACC-024 — Paying installments ahead

**Description:** Part or all of the pending installments of a card purchase, a loan, a mortgage or a bank loan is paid before its dates. The user chooses to finish sooner or to pay less in each installment, after seeing what each choice leaves.

**Actor:** user · **Trigger:** asking to pay ahead the installments of a planned payment

**Preconditions**
- The plan has pending installments and none of them is overdue.

**Main flow**
1. The system shows the pending principal and how many installments are left.
2. The user gives an amount. For each choice the system shows the installments left, the next one and the interest saved (BR-ACC-029); "fewer installments" is chosen at first.
3. The system proposes the account that pays (BR-ACC-028) and, when it is in another currency, shows what leaves it (BR-PLN-010).
4. The user changes what they need and confirms.
5. The system records the transfer to the debt, or the repayment of the bank loan, and replaces the pending installments.

**Alternative and error flows**
- **A1 — Everything pending:** no installments are left, so there is nothing to choose; the system shows the interest saved.
- **A2 — A single installment pending:** both choices leave the same, so there is nothing to choose.
- **A3 — An overdue installment** (BR-ACC-029): nothing is recorded; it is paid first (FR-PLN-005).
- **A4 — More than what is pending** (BR-ACC-029): nothing is recorded.
- **A5 — Not enough balance** (BR-ACC-004): nothing is recorded.
- **A6 — Deleting it:** while it is the latest transaction of its accounts (BR-TRX-010), the installments it replaced return.
- **A7 — Without a connection:** it is recorded on the device and uploaded later (BR-XCT-008); when an account is a joint one, it needs a connection.

**Postconditions**
- The debt is lower by the whole amount, the pending installments add up to what the plan still owes, and income, expenses and budgets do not change (BR-STA-002).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money, in the currency of the debt | yes | 0.01–pending principal | — | BR-ACC-029 |
| choice | fewer or lower installments | yes | — | fewer | BR-ACC-029 |
| account that pays | reference | yes | an enabled account that is not a debt account; for a bank loan, in its currency | the one of BR-ACC-028 | BR-ACC-016, BR-DBT-003 |

**Acceptance criteria**

- **AC-ACC-024-01 — Finishing sooner (BR-ACC-029)**
  Given a purchase of 1,200,000.00 with "Visa", whose installments go down, in 12 installments at 2 % a month, none paid
  When the user pays 400,000.00 ahead with fewer installments
  Then 8 installments of 100,000.00 of principal are left on their first dates, the next one with 16,000.00 of interest; 84,000.00 of interest are saved, and the debt is 800,000.00
- **AC-ACC-024-02 — Paying less in each (BR-ACC-029)**
  Given the same purchase
  When the user pays 600,000.00 ahead with lower installments
  Then 12 installments of 50,000.00 of principal are left, the next one with 12,000.00 of interest, and 78,000.00 are saved
- **AC-ACC-024-03 — A loan (BR-ACC-029)**
  Given a loan of 10,000,000.00 in 12 months at 1 % a month, with installments of 888,487.89
  When the user pays 3,000,000.00 ahead
  Then with fewer installments 9 are left, of 888,487.89 but the last one, which is not higher; with lower ones 12 are left, those of a loan of 7,000,000.00; and the first choice saves more interest
- **AC-ACC-024-04 — Everything (A1)**
  Given the purchase of AC-ACC-024-01
  When the user pays 1,200,000.00 ahead
  Then no installments are left and all their interest, 156,000.00, is saved
- **AC-ACC-024-05 — What cannot be paid ahead (A3, A4, A5)**
  Given a plan
  When the user pays ahead with an overdue installment, with none pending, more than what is pending, or more than the account has
  Then nothing is recorded and the installments do not change
- **AC-ACC-024-06 — Deleting it (A6)**
  Given a payment ahead that is the latest transaction of its accounts
  When the user deletes it
  Then both accounts, the installments and their amounts are as before it
- **AC-ACC-024-07 — From another currency (BR-PLN-010)**
  Given "Visa" in COP and "Dollars" in USD
  When the user pays installments of "Visa" ahead from "Dollars"
  Then the converted amount leaves "Dollars" and the debt goes down by the amount in COP
- **AC-ACC-024-08 — A bank loan (BR-DBT-015)**
  Given a bank loan with 12 pending installments
  When the user asks to pay it from their debts
  Then its installments are offered; and paying half of it ahead with fewer installments leaves half of the debt, due with its last installment, until that payment is deleted
- **AC-ACC-024-09 — Seeing before choosing (A1, A4)**
  Given a plan with pending installments
  When the user gives an amount
  Then what each choice leaves is shown; with everything pending no choice is asked, and an amount above it is said before confirming
- **AC-ACC-024-10 — A purchase with equal installments (BR-ACC-029, BR-ACC-013)**
  Given the purchase of AC-ACC-014-11 with its first installment paid
  When the user pays 200,000.00 ahead
  Then with fewer installments 3 are left, two of 107,115.49 and one of 102,845.12, and 18,501.32 of interest are saved; with lower ones 5 are left, of 64,683.81 but the last one, and 12,158.38 are saved
- **AC-ACC-024-11 — Interest that was waiting (BR-ACC-029, BR-ACC-013)**
  Given the purchase of AC-ACC-014-12 with its first installment paid
  When the user pays 200,000.00 ahead, or everything
  Then the next installment still has the 12,000.00 of the first month besides its own interest; when everything was paid, it has only them

**Edge cases**
- A transfer to the card or loan made without this flow lowers the debt and does not change the installments; the system says so before recording it.
- A plan recorded before this requirement needs a connection once, to receive its rate.

**Traceability:** FR-ACC-024 · BR-ACC-004, BR-ACC-016, BR-ACC-028, BR-ACC-029, BR-DBT-015, BR-PLN-010, BR-STA-002, BR-TRX-010 · DEC-241 · Q-ACC-005

### FR-ACC-025 — Handling fee of a card

**Description:** The user says that a card has a handling fee and the system reminds each charge. It is a planned payment of the card (FR-PLN-001).

**Actor:** user · **Trigger:** creating a card; asking for the fee of a card

**Preconditions**
- The card exists or is being created.

**Main flow**
1. The user says that the card has a handling fee and enters its amount, the date of its first payment and how often it is charged.
2. The system validates them (BR-ACC-030) and asks the user to confirm (BR-XCT-010).
3. The user confirms; the charges to come are among the planned payments. Nothing is paid.

**Alternative and error flows**
- **A1 — Not valid** (BR-ACC-030, BR-PLN-002): nothing is saved, neither the card when it is new.
- **A2 — Changing it:** the new amount applies to every charge not paid yet.
- **A3 — Removing it:** the charges owed and to come go; what was paid stays.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.00 | — | BR-ACC-030 |
| first payment | date | yes | today or later, day 1–28 | today, or the 1st of next month after day 28 | BR-ACC-030, BR-PLN-002 |
| frequency | enum | yes | every month, every 3 months, every year | every month | BR-ACC-030 |

**Acceptance criteria**

- **AC-ACC-025-01 — Charged where the card spends (BR-ACC-030)**
  Given the debit card "Visa debit" of "Bank"
  When the user gives it a fee of 15,000.00 from 2026-03-15 every month, and later moves the card to "Payroll", in the same currency
  Then the balance of "Bank" does not change, the fee is among the planned payments, and after the move it is charged to "Payroll"
- **AC-ACC-025-02 — Paying one (FR-PLN-005)**
  Given that fee and "Bank" with 500,000.00
  When the user confirms the first charge and then deletes the card
  Then the balance is 485,000.00, the expense stays, and no charge is left
- **AC-ACC-025-03 — With a new debit card**
  Given a user creating a debit card
  When they say it has a fee without an amount, and then with 15,000.00 every 3 months
  Then the first time nothing is saved, and the second the card and its fee are
- **AC-ACC-025-04 — With a new credit card**
  Given a user creating a credit card
  When they choose the account it is paid from and a fee of 20,000.00
  Then the card has both, and its fee is charged to the card itself

**Traceability:** FR-ACC-025 · BR-ACC-030, BR-PLN-002, BR-XCT-010 · DEC-248

### FR-ACC-026 — Paying what is owed of a handling fee

**Description:** The charges not paid add up; the user pays them together, as far as the money goes.

**Actor:** user · **Trigger:** looking at a card with charges owed

**Preconditions**
- The card has a handling fee with a charge dated today or earlier that was neither paid nor skipped.

**Main flow**
1. The system shows how many charges are owed, their sum and how many the money covers (BR-ACC-031).
2. The user asks to pay and confirms.
3. The system records one expense for each covered charge, the oldest first.

**Alternative and error flows**
- **A1 — Not enough for all:** the covered ones are paid, the user is told that the rest is still owed.
- **A2 — Not enough for the oldest** (BR-ACC-031): nothing is recorded.

**Acceptance criteria**

- **AC-ACC-026-01 — It adds up (BR-ACC-031)**
  Given a fee of 15,000.00 every month and an account without money
  When three charges pass
  Then 45,000.00 are owed and none was paid by itself
- **AC-ACC-026-02 — The oldest first (BR-ACC-031)**
  Given three charges of 15,000.00 owed and 32,000.00 in the account
  When the user pays what is owed
  Then the two oldest are paid whole and the third is still owed
- **AC-ACC-026-03 — Seen and paid in the card**
  Given the case of AC-ACC-026-02
  When the user looks at the card and pays
  Then they see the three charges and that the money covers two, and after paying, that one is left and the balance is 2,000.00
- **AC-ACC-026-04 — A credit card (BR-ACC-031)**
  Given a credit card with a limit of 20,000.00, no debt and two charges of 15,000.00 owed
  When the user pays what is owed
  Then one is paid, the card owes 15,000.00, and the other is still owed

**Traceability:** FR-ACC-026 · BR-ACC-004, BR-ACC-031, BR-PLN-010 · DEC-248 · Q-ACC-006

### FR-ACC-027 — Pockets of an account

**Description:** Money of an account set aside under a name.

**Actor:** user · **Trigger:** looking at an account

**Preconditions**
- The account is general, cash, checking or savings, enabled and not joint.

**Main flow**
1. The user gives a name, a color and an icon, and confirms.
2. The system creates the pocket, empty.
3. The user can change its data or, when it holds nothing, delete it, after confirming.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30, unique in the account | — | BR-ACC-032 |
| color | color | yes | — | that of the account | BR-ACC-032 |
| icon | icon | yes | from the catalog | — | BR-ACC-032 |

**Acceptance criteria**

- **AC-ACC-027-01 — Create, change and delete (BR-ACC-032)**
  Given "Nequi" with 500,000.00 and the pocket "Trip" with 200,000.00
  When the user renames it to "Beach", takes out the 200,000.00 and later deletes it
  Then every device of theirs shows it, and the 500,000.00 are available
- **AC-ACC-027-02 — Which accounts and how many (BR-ACC-032)**
  Given a general account, an investment account, a joint account and an account with 10 pockets
  When the user creates a pocket in each
  Then the general account has it, and the other three are refused, each with its reason
- **AC-ACC-027-03 — Names (BR-ACC-032)**
  Given the pocket "Trip"
  When the user creates "trip" in the same account
  Then it is refused; in another account it is accepted
- **AC-ACC-027-04 — Seen in the account**
  Given "Nequi" with 500,000.00 and 200,000.00 in "Trip"
  When the user opens the account
  Then they see the balance, 300,000.00 available, 200,000.00 in pockets and the pocket with its amount
- **AC-ACC-027-05 — The account keeps what they need (BR-ACC-032)**
  Given an account without transactions, with 500,000.00 and 200,000.00 in a pocket
  When the user changes it to investment, changes its currency or lowers its initial balance to 199,999.99
  Then it is refused; deleting the account deletes its pockets
- **AC-ACC-027-06 — Not with money in it (BR-ACC-032)**
  Given the pocket "Trip" with 200,000.00
  When the user deletes it
  Then it is refused and they are told to take the money out first; once it holds 0.00 it is deleted
- **AC-ACC-027-07 — The color of the account (DEC-326)**
  Given an account with the color #C2185B, which is not one of the theme
  When the user creates a pocket in it choosing the color of the account
  Then the pocket has #C2185B, and keeps it when the account changes to another color

**Traceability:** FR-ACC-027 · BR-ACC-032 · DEC-253, DEC-279, DEC-309

### FR-ACC-028 — Put money in a pocket and take it out

**Description:** Moves money between what is available and a pocket of the same account.

**Actor:** user · **Trigger:** choosing a pocket

**Main flow**
1. The user types an amount and confirms.
2. The system changes what the pocket holds and keeps the date and the amount. The balance of the account does not change and no transaction is recorded.

**Acceptance criteria**

- **AC-ACC-028-01 — Put in (BR-ACC-032)**
  Given "Nequi" with 500,000.00 and nothing set aside
  When the user puts 200,000.00 in "Trip"
  Then the balance is 500,000.00, 300,000.00 are available and the history has 200,000.00 with its date; 500,000.01 is refused
- **AC-ACC-028-02 — Take out (BR-ACC-032)**
  Given "Trip" with 200,000.00
  When the user takes out 50,000.00
  Then it holds 150,000.00; taking out 150,000.01 is refused
- **AC-ACC-028-03 — It is not spent (BR-ACC-032)**
  Given "Nequi" with 500,000.00 and 200,000.00 in "Trip"
  When the user records an expense or a transfer of 300,000.01, or lowers or deletes the income the money came from
  Then it is refused, saying that the money is in pockets; with 500,000.01 the balance is not enough (BR-ACC-004)
- **AC-ACC-028-04 — What is available**
  Given the same account
  When the home and the widget show the available money
  Then they count 300,000.00, and the net worth 500,000.00
- **AC-ACC-028-05 — A rejected repayment (BR-DBT-014)**
  Given a repayment Ana recorded, whose 50,000.00 are already in a pocket
  When Luis rejects it
  Then the debt is pending again and the money stays as an income of Ana marked "Rejected repayment"

**Traceability:** FR-ACC-028 · BR-ACC-032, BR-ACC-004 · DEC-253

### FR-ACC-029 — Adjust the balance

**Description:** When the bank says another figure, the user writes it and records what is missing.

**Actor:** user · **Trigger:** adjusting the balance of an enabled account

**Main flow**
1. The user writes what the account really holds or, in an account of debt, what is really owed.
2. The system says which transaction is missing and for how much (BR-ACC-033).
3. The user completes it, at least with its category, and records it (FR-TRX-001, FR-TRX-002).

**Alternative and error flows**
- **A1 — Same balance** (BR-ACC-033): nothing is missing.
- **A2 — A credit card, a loan or a mortgage owes less** (BR-ACC-033): the user is told to record the payment.

**Postconditions**
- The balance is the one written, once the transaction is recorded.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| realBalance | money | yes | 0–999,999,999.99 | none | BR-ACC-033 |

**Acceptance criteria**

- **AC-ACC-029-01 — Less money than it says (BR-ACC-033)**
  Given a savings account with 500,000.00
  When the user writes that it holds 488,000.00
  Then an expense of 12,000.00 is proposed; with 503,000.00 it would be an income of 3,000.00
- **AC-ACC-029-02 — Accounts of debt (BR-ACC-033)**
  Given a credit card that owes 10,000.00
  When the user writes that 10,500.00 are owed
  Then an expense of 500.00 is proposed; a loan that owes more, the same
- **AC-ACC-029-03 — Nothing to propose (BR-ACC-033)**
  Given a credit card, a loan or a mortgage that owes 10,000.00
  When the user writes that 9,000.00 are owed, or 10,000.00
  Then nothing is proposed and the user is told why

**Traceability:** FR-ACC-029 · BR-ACC-033, BR-TRX-003, BR-ACC-004 · DEC-259, DEC-281

### FR-ACC-030 — Statement of a credit card

**Description:** The card follows the cut-off and payment days of the bank.

**Actor:** user · **Trigger:** creating or editing a credit card, or opening one that owes something

**Preconditions**
- The account is a credit card.

**Main flow**
1. The user gives the cut-off day and the payment day of the card.
2. The installments of each new purchase or cash advance fall due on the payment day of its statement and of the following months.
3. The system shows what the last statement still asks for, until when it is paid and when the next one is cut.

**Alternative and error flows**
- **A1 — No days**: the first installment falls due one month after the purchase and no statement is shown.
- **A2 — One day alone, or out of range** (BR-ACC-034): the card is not saved.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| cut-off day | integer | with the payment day | 1–31 | none | BR-ACC-034 |
| payment day | integer | with the cut-off day | 1–31 | none | BR-ACC-034 |

**Postconditions**
- In plans that already existed, what no closed statement has charged yet moves to the new days (FR-ACC-041).

**Acceptance criteria**

- **AC-ACC-030-01 — Which statement (BR-ACC-034)**
  Given a card cut on day 15 and paid on day 5
  When a purchase in 3 installments is made on 2026-01-15 and another on 2026-01-16
  Then the first one falls due on 2026-02-05, 2026-03-05 and 2026-04-05, and the second starts on 2026-03-05
- **AC-ACC-030-02 — Months without the day (BR-ACC-034)**
  Given a card cut on day 10 and paid on day 30
  When a purchase in 3 installments is made on 2026-02-01
  Then they fall due on 2026-02-28, 2026-03-30 and 2026-04-30
- **AC-ACC-030-03 — What the statement asks for (BR-ACC-034, BR-ACC-028)**
  Given that first card, which owes 1,000,000.00 without installments, 400,000.00 of them bought after the last cut
  When the user opens it on 2026-01-20
  Then the last statement asks for 600,000.00 until 2026-02-05, the next cut is on 2026-02-15, and 600,000.00 is proposed to pay
- **AC-ACC-030-04 — Both or none (BR-ACC-034)**
  Given a new credit card
  When the user gives only the cut-off day, or a day 0 or 32
  Then it is not saved; without any of the two it is
- **AC-ACC-030-05 — A card with what it owes and its days (BR-ACC-034, BR-ACC-003)**
  Given a new credit card with a limit of 5,000,000.00
  When the user says that it owes 1,250,000.00, is cut on the 15th and paid on the 2nd
  Then it is saved with a balance of −1,250,000.00 and both days

**Edge cases**
- On the day of the cut, its statement is still open.
- A statement that was not paid in time is shown as due; the app calculates no late interest.

**Traceability:** FR-ACC-030 · BR-ACC-034, BR-ACC-013, BR-ACC-028 · DEC-268, DEC-276, DEC-300

### FR-ACC-031 — Part of each income to a pocket

**Description:** A pocket fills by itself with a percentage of what comes into its account.

**Actor:** user / system · **Trigger:** creating or changing a pocket; recording an income

**Preconditions**
- The account can have pockets (BR-ACC-032).

**Main flow**
1. The user gives the pocket the percentage it takes.
2. An income is recorded in the account, by the user or by confirming a planned one.
3. The system puts the part of each pocket in it and keeps it in its history.

**Alternative and error flows**
- **A1 — The percentages add up to more than 100** (BR-ACC-035): the pocket is not saved.
- **A2 — The income is corrected or deleted** (BR-ACC-035): the parts are corrected with it.

**Postconditions**
- The balance of the account has the whole income; what is available, the income less the parts.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| incomePercent | percentage | no | above 0, up to 100, two decimals; 100 for all the pockets of the account | none | BR-ACC-035 |

**Acceptance criteria**

- **AC-ACC-031-01 — An income is shared (BR-ACC-035)**
  Given "Nequi" with the pockets "Trip", 10 %, and "House", 33.33 %
  When an income of 100,000.01 is recorded in it
  Then "Trip" receives 10,000.00 and "House" 33,330.00, and the balance grows by the whole income
- **AC-ACC-031-02 — Corrected, moved or deleted (BR-ACC-035)**
  Given that income
  When the user corrects its amount to 50,000.00, and later deletes it
  Then "Trip" is left with 5,000.00 and then with nothing; if part of it was taken out before, it gives back only what it holds
- **AC-ACC-031-03 — What is not shared, and the limits (BR-ACC-035)**
  Given a pocket that takes 60 %
  When a transfer, a borrowed amount, a refund or a cashback arrives in the account, or another pocket asks for 40.01 %
  Then nothing goes to the pocket, and the other one is refused

**Edge cases**
- An income recorded without connection is shared at once on the device; the server reaches the same parts.
- An income recorded before the pocket took part is not shared when it is corrected.

**Traceability:** FR-ACC-031 · BR-ACC-035, BR-ACC-032 · DEC-278

### FR-ACC-032 — Disable and enable an account

**Description:** An account that was closed at the bank, or is no longer used, stops being offered and keeps its history.

**Actor:** user · **Trigger:** disabling or enabling an account

**Preconditions**
- The user owns the account.

**Main flow**
1. The user disables the account and confirms.
2. The system disables it and ends its planned payments (BR-ACC-036).
3. The user enables it again whenever they want.

**Alternative and error flows**
- **A1 — The balance is not 0** (BR-ACC-036): the account stays as it was.

**Postconditions**
- The account cannot be chosen for anything new; its history can still be opened and searched.

**Data and validations**
- None.

**Acceptance criteria**

- **AC-ACC-032-01 — Only at zero balance (BR-ACC-036)**
  Given an account with a balance of 100.00
  When the user disables it
  Then it is refused, and with a balance of 0 it is accepted
- **AC-ACC-032-02 — Its planned payments end (BR-ACC-036)**
  Given an account with a planned payment that never became a transaction
  When the user disables it
  Then the planned payment is deleted
- **AC-ACC-032-03 — Not chosen for anything new (BR-ACC-036)**
  Given a disabled account
  When a new transaction, planned payment, debt, budget or goal asks for it
  Then it is refused
- **AC-ACC-032-04 — Only its name and description change (BR-ACC-036)**
  Given a disabled account
  When the user changes its name, and later its color
  Then the name is saved and the color is refused; once enabled, the color is saved
- **AC-ACC-032-05 — What already had it keeps it (BR-ACC-036)**
  Given a budget and a goal with an account that is later disabled
  When the user changes the amount of either
  Then it is saved and still has that account

**Edge cases**
- An account changed on another device while this one was offline is checked again by the server.

**Traceability:** FR-ACC-032 · BR-ACC-036 · DEC-177, DEC-194, DEC-195

### FR-ACC-033 — How a credit card charges

**Description:** Banks charge in different ways. The card starts with the usual one and the user changes what is different in theirs, when they find out.

**Actor:** user · **Trigger:** saying how the card charges, or keeping for the card what is being recorded

**Preconditions**
- The account is an enabled credit card of the user.

**Main flow**
1. The user says what is different in their bank: whether the installments go down, whether the first payment of a purchase has no interest, how many installments the bank sets, and whether a purchase in one installment has interest.
2. When something pending would change, the user chooses whether it is calculated again (BR-ACC-037).
3. The system saves it, and proposes it in each new purchase or cash advance.

**Alternative and error flows**
- **A1 — While recording:** the number of installments of a cash advance or of a purchase in another currency, and the interest of a purchase in one installment, can be kept for the card when they are not what it remembers.
- **A2 — Out of range** (BR-ACC-037): nothing changes.
- **A3 — A disabled account, or one that is not a credit card** (BR-ACC-036, BR-ACC-037): it is refused.
- **A4 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).

**Postconditions**
- No balance and no transaction changes.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| installments go | enum | no | the same every month, going down | the same | BR-ACC-037 |
| first payment without interest | yes/no | no | — | no | BR-ACC-037 |
| installments of cash advances, of purchases in another currency, of other purchases | integer | no | 1–60 | none | BR-ACC-037 |
| interest in one installment | yes/no | no | — | no | BR-ACC-037 |
| what is pending too | yes/no | no | — | no | BR-ACC-037 |

**Acceptance criteria**

- **AC-ACC-033-01 — What a card proposes (BR-ACC-037)**
  Given "Visa", which remembers 36 installments for cash advances and 24 for purchases in another currency
  When the user starts a cash advance, a purchase in another currency and one in its own
  Then 36, 24 and 1 installments are proposed, and each one can be changed
- **AC-ACC-033-02 — Keeping it while recording (A1)**
  Given "Visa", which remembers nothing
  When the user records a cash advance in 36 installments and says that it is always so on this card
  Then the next cash advance proposes 36, and a purchase still proposes 1
- **AC-ACC-033-03 — Range and kind of account (A2, A3)**
  Given a card and a savings account
  When 0 or 61 installments are given, or anything is given to the savings account
  Then it is refused; 1 and 60 are accepted
- **AC-ACC-033-04 — A purchase in one installment with interest (BR-TRX-032)**
  Given a card at 2 % a month that remembers that one installment has interest
  When the user records a purchase of 300,000.00 in 1 installment as it is proposed
  Then one installment of 306,000.00 is planned
- **AC-ACC-033-05 — Only what comes next (BR-ACC-037)**
  Given a purchase in 6 equal installments
  When the user says that the installments go down, without calculating again what is pending
  Then those of that purchase stay and those of the next purchase go down
- **AC-ACC-033-06 — What is pending too (BR-ACC-037)**
  Given a purchase of 1,200,000.00 in 12 installments at 2 % a month that go down, with 3 paid, and one of 400,000.00 in 4 free of interest
  When the user says that they are the same every month, also what is pending
  Then the 9 left keep their dates and are 110,263.89 but the last one, 110,263.92; the 3 paid and the purchase free of interest stay as they were
- **AC-ACC-033-07 — What a payment ahead replaced (BR-ACC-037, BR-ACC-029)**
  Given that purchase with a payment ahead made after its third installment
  When the user has what is pending calculated again and then deletes that payment
  Then the 9 installments return as in AC-ACC-033-06

**Edge cases**
- The first payment without interest applies again only to purchases with none of their installments paid.
- A version of the app from before this decision does not send how the card charges: what the card has stays (NFR-COMP-003).

**Traceability:** FR-ACC-033 · BR-ACC-037, BR-ACC-013, BR-ACC-029, BR-TRX-022, BR-TRX-032 · DEC-295

### FR-ACC-034 — Installments recorded before saying how the card charges

**Description:** Until DEC-295 the installments of every card went down. The system cannot know whether the bank charges that way, so it asks.

**Actor:** user · **Trigger:** opening a credit card with pending installments that go down

**Preconditions**
- The user never said how the card charges, and one of its plans with interest has 2 or more pending installments that go down.

**Main flow**
1. The system asks whether the bank charges the same every month.
2. The user says yes: what is pending is calculated again (BR-ACC-037).

**Alternative and error flows**
- **A1 — No:** the card keeps charging installments that go down, also in new movements.

**Postconditions**
- The card says how it charges, so the system does not ask again.

**Data and validations**
- None.

**Acceptance criteria**

- **AC-ACC-034-01 — When it asks (FR-ACC-034)**
  Given a card with a purchase in 12 installments that go down
  When the user opens it
  Then the system asks; it does not ask on a card without them, with one left, free of interest, or that already said how it charges
- **AC-ACC-034-02 — Yes (BR-ACC-037)**
  Given that card
  When the user says yes
  Then the pending installments are the same every month, and the system does not ask again
- **AC-ACC-034-03 — No (A1)**
  Given that card
  When the user says no
  Then nothing pending changes, the next purchase goes down too, and the system does not ask again
- **AC-ACC-034-04 — A card from before with a new purchase (BR-ACC-013)**
  Given that card, whose user has not answered
  When a new purchase in installments is recorded
  Then its installments are the same every month and the earlier ones still go down

**Traceability:** FR-ACC-034 · BR-ACC-037, BR-ACC-013 · DEC-295

### FR-ACC-035 — What the debt of a credit card costs

**Description:** A credit card says how much is paid on its next date, how much is owed and what that debt costs: the interest expected when the minimum is always paid, the interest already paid and the total. The figures follow what is recorded; nothing else is asked.

**Actor:** user · **Trigger:** consulting a credit card

**Preconditions**
- The account is a credit card of the user.

**Main flow**
1. The system shows the minimum payment, until when it is paid and what the payment after it will be (BR-ACC-038).
2. The system shows what is owed (BR-ACC-028), the interest expected, the interest paid, what was saved by paying ahead when there is something, and what is left to pay in total (BR-ACC-039).

**Alternative and error flows**
- **A1 — The card owes nothing:** every figure is 0.
- **A2 — The date of the payment is past:** the system says that it is late.
- **A3 — The card has no days** (BR-ACC-034): the date is that of the next installment, or none; the system says that its days are missing.

**Postconditions**
- Nothing changes.

**Data and validations**
- None.

**Acceptance criteria**

The card of these criteria is "Visa", at 2 % a month for purchases and 2.5 % for cash advances, cut on day 15 and paid on day 5. Its laptop, a purchase of 528,767.06 in 12 installments of 50,000.00 recorded on 2026-10-10, has 2 paid. Today is 2026-12-20.

- **AC-ACC-035-01 — Nothing owed (A1)**
  Given a new card, another whose only purchase was paid whole, and another whose handling fee is charged tomorrow
  When the user looks at them
  Then the minimum payment, what is owed, the interest expected, the interest paid and the total of both are 0
- **AC-ACC-035-02 — Installments and a purchase in one (BR-ACC-038, BR-ACC-039)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-14
  When the user looks at it
  Then the minimum payment is 150,000.00 until 2027-01-05 and the next one 50,000.00; it owes 549,129.25, the interest expected is 71,232.94, the interest paid 20,362.19 and the total 600,000.00
- **AC-ACC-035-03 — Bought after the cut (BR-ACC-034)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-16
  When the user looks at it
  Then the minimum payment is 50,000.00 until 2027-01-05 and the next one 150,000.00
- **AC-ACC-035-04 — What raises the interest expected (BR-ACC-039)**
  Given "Visa"
  When a purchase of 100,000.00 in one installment with interest and another in 4 free of interest are recorded, the interest expected is still 71,232.94, and the total has the 2,000.00 of interest of the first
  Then a cash advance of 100,000.00 in 36 installments raises it to 124,058.53
- **AC-ACC-035-05 — Paying ahead (BR-ACC-039)**
  Given "Visa" after its installment of January was paid, with 408,111.84 owed
  When the user pays 100,000.00 ahead with fewer installments
  Then the next payment is still 50,000.00, the interest expected is still 71,232.94, 17,790.50 of it are saved, and the total is 332,209.50
- **AC-ACC-035-06 — Something overdue (A2)**
  Given "Visa", whose installment of January was not paid
  When the user looks at it on 2027-01-08, and again on 2027-01-20, after the next cut
  Then the first time the minimum payment is 50,000.00 and is late, and the second it is 100,000.00 until 2027-02-05, 50,000.00 of them late; the interest expected does not change
- **AC-ACC-035-07 — Charges of the handling fee (BR-ACC-038)**
  Given "Visa" with a handling fee of 20,000.00 a year charged on 2026-12-12 and not recorded yet
  When the user looks at it
  Then the minimum payment is 70,000.00, of which 20,000.00 are of the fee, and the next one 50,000.00; what is owed does not have the fee
- **AC-ACC-035-08 — A card without its days (A3)**
  Given a card without its days, with one purchase in installments due on the 10th of each month, another due on the 28th, and 30,000.00 without installments
  When the user looks at it on the 5th
  Then the minimum payment has one installment of each and the 30,000.00, until the 10th, and the next one has one installment of each
- **AC-ACC-035-09 — More paid than what has no installments (BR-ACC-038)**
  Given "Visa" and a transfer of 30,000.00 to it, which does not change its installments
  When the user looks at it
  Then the minimum payment is 20,000.00, the next one 50,000.00, and the total 470,000.00
- **AC-ACC-035-10 — Hidden amounts (BR-SET-002)**
  Given the user hides the amounts
  When they look at "Visa"
  Then no figure of what it costs is shown
- **AC-ACC-035-11 — Something charged with other days (BR-ACC-038)**
  Given "Visa", that from today on is cut on day 25 and paid on day 10
  When the user looks at it
  Then the minimum payment is 50,000.00 until 2027-01-05, when the installment already charged is due, and the next one 50,000.00, on 2027-02-10
- **AC-ACC-035-12 — In favor, and something bought after the cut (BR-ACC-038)**
  Given "Visa" and a transfer of 100,000.00 to it, which does not change its installments
  When 80,000.00 are bought in one installment on 2026-12-20
  Then nothing is asked for until 2027-01-05, as before that purchase, the minimum payment is 80,000.00 until 2027-02-05 and the next one 50,000.00; and it is the same when the transfer was made before the cut
- **AC-ACC-035-13 — Paid with a transfer (BR-ACC-038)**
  Given "Visa" and a transfer of 50,000.00 to it on 2026-12-28, which does not confirm its installment of January
  When the user looks at it on 2027-01-20, and again after buying 80,000.00 in one installment that day
  Then both times the minimum payment is 50,000.00 until 2027-02-05 and nothing is late; the next one is 50,000.00 the first time and 130,000.00 the second
- **AC-ACC-035-14 — Overdue without installments (A2, BR-ACC-038)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-14 and 30,000.00 on 2027-01-10, and nothing was paid
  When the user looks at it on 2027-01-20, and again after a transfer of 160,000.00
  Then the first time the minimum payment is 230,000.00 until 2027-02-05, 150,000.00 of them late, and the second it is 70,000.00 and nothing is late
- **AC-ACC-035-15 — A new card that already owed something (BR-ACC-034)**
  Given a card created on 2026-12-20, cut on day 25 and paid on day 10, with a debt of 300,000.00
  When the user looks at it that day, and on 2027-01-12 without having paid it
  Then the first time the minimum payment is 300,000.00 until 2027-01-10 and nothing is late, and the second all of it is late
- **AC-ACC-035-16 — What came back (BR-ACC-038, BR-TRX-031)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-14 and 60,000.00 on 2026-12-18
  When 40,000.00 of the first purchase and 10,000.00 of the second come back
  Then the minimum payment is 110,000.00 until 2027-01-05 and the next one 100,000.00

**Edge cases**
- A payment day past without anything left to pay in it: the minimum payment is that of the following one.
- Interest that waits for the second payment (BR-ACC-013) is in that payment, not in the first.
- A balance in favor of the user covers the first payments; when it covers all of them, every figure but the interest expected and paid is 0.

**Traceability:** FR-ACC-035 · BR-ACC-038, BR-ACC-039, BR-ACC-028, BR-ACC-034, BR-TRX-031 · DEC-296, DEC-300, DEC-305

### FR-ACC-036 — What each purchase and cash advance costs

**Description:** The figures of a card, one purchase and one cash advance at a time, to know which one costs more and when it ends.

**Actor:** user · **Trigger:** asking for the detail of what a card owes

**Preconditions**
- The credit card has purchases or cash advances with pending installments, or something owed without them.

**Main flow**
1. The system lists each purchase and cash advance with pending installments, the newest first: how many are left of how many, the amount of the next one, the date of the last one, what is owed of it, the interest expected and paid, what was saved by paying ahead, and what is left to pay (BR-ACC-039).
2. The system adds, apart, what the card owes without installments (BR-ACC-028).
3. The user can go from each one to its installments (FR-PLN-005, FR-ACC-024).

**Alternative and error flows**
- **A1 — Nothing in installments:** only what is owed without them is listed.

**Postconditions**
- Nothing changes.

**Data and validations**
- None.

**Acceptance criteria**

The card is that of FR-ACC-035.

- **AC-ACC-036-01 — Each one apart (BR-ACC-039)**
  Given "Visa" with, besides its laptop, a cash advance of 100,000.00 in 36 installments and 30,000.00 bought in one
  When the user asks for the detail
  Then the laptop has 10 of 12 installments left, the next one of 50,000.00 and the last one on 2027-10-05, 449,129.25 owed, 71,232.94 of interest expected and 20,362.19 paid; the advance has 36 of 36, of 4,245.16, 100,000.00 owed and 52,825.59 expected; and 30,000.00 are owed without installments
- **AC-ACC-036-02 — They add up to the card (BR-ACC-039)**
  Given that card
  When the figures of each one and what is owed without installments are added up
  Then they are those of FR-ACC-035
- **AC-ACC-036-03 — A refund (BR-TRX-031)**
  Given 100,000.00 of the laptop come back
  When the user asks for the detail
  Then its next installment is of 38,867.35, the interest expected drops 11,326.52 and nothing is saved
- **AC-ACC-036-04 — One paid whole (BR-ACC-039)**
  Given the last installment of a purchase is paid
  When the user asks for the detail
  Then that purchase is no longer listed

**Edge cases**
- A purchase whose plan was calculated again (BR-ACC-037) keeps the interest it paid; the interest expected is that of its new installments.

**Traceability:** FR-ACC-036 · BR-ACC-039, BR-ACC-028 · DEC-296

### FR-ACC-037 — How a movement changes the next payments

**Description:** While a purchase, a cash advance or money that comes back is being recorded, the system says what the next payment of the card will be with it, and the one after it.

**Actor:** user · **Trigger:** giving the amount, the installments, the interest or the day of a purchase or cash advance with a credit card; or the amount of a refund, of the cashback of a purchase (FR-TRX-031) or of that of a card (FR-TRX-034)

**Preconditions**
- A new movement is being recorded, with a credit card and an amount above 0.

**Main flow**
1. The system calculates the payments of the card with the movement (BR-ACC-013, BR-ACC-038, BR-TRX-031) and shows the first one and the one after it against what they are now.

**Alternative and error flows**
- **A1 — The movement enters the following statement:** the first payment stays as it is and the one after it changes.
- **A2 — The card had nothing to pay:** only what the payment will be is said.
- **A3 — A movement that already exists is being changed, or its amount is in another currency without a rate:** nothing is said.

**Postconditions**
- Nothing is recorded.

**Data and validations**
- None.

**Acceptance criteria**

The card is that of FR-ACC-035.

- **AC-ACC-037-01 — In one installment (BR-ACC-038)**
  Given a purchase of 100,000.00 that happened on 2026-12-14
  When the user gives its amount
  Then the system says that the payment of 2027-01-05 goes from 50,000.00 to 150,000.00 and that the next one is 50,000.00 again
- **AC-ACC-037-02 — After the cut (A1)**
  Given the same purchase, of today
  When the user gives its amount
  Then the payment of 2027-01-05 is still 50,000.00 and the next one goes from 50,000.00 to 150,000.00
- **AC-ACC-037-03 — In several installments (BR-ACC-013)**
  Given a purchase of 100,000.00 in 4 installments that happened on 2026-12-14
  When it has interest, and when it is free of interest
  Then both payments go from 50,000.00 to 76,262.38 with interest, and to 75,000.00 without it
- **AC-ACC-037-04 — A card with nothing to pay (A2)**
  Given a card that owes nothing, paid on day 5
  When the user gives 100,000.00 for a purchase in one installment
  Then the system says that its first payment will be of 100,000.00, and nothing of the one after it
- **AC-ACC-037-05 — Changing a movement (A3)**
  Given the last purchase of "Visa"
  When the user changes it
  Then nothing is said of the next payments
- **AC-ACC-037-06 — Money that comes back (BR-TRX-031)**
  Given "Visa"
  When the user gives 100,000.00 for a refund of its purchase
  Then both payments go from 50,000.00 to 38,867.35
- **AC-ACC-037-07 — Cashback of the card (BR-TRX-034)**
  Given "Visa"
  When the user gives 20,000.00 for the cashback of the card
  Then the payment of 2027-01-05 goes from 50,000.00 to 30,000.00 and the next one is 50,000.00 again

**Traceability:** FR-ACC-037 · BR-ACC-038, BR-ACC-013, BR-TRX-031, BR-TRX-034 · DEC-296, DEC-307

### FR-ACC-038 — Installments of what a credit card already owed

**Description:** A card that already had a debt when it was recorded says nothing of how it is paid. With what the user paid the last time the system knows how many installments are left and what they will cost.

**Actor:** user · **Trigger:** creating a credit card with a debt, or saying how something that the card owes without installments is paid

**Preconditions**
- The account is an enabled credit card of the user that owes something without installments (BR-ACC-028).

**Main flow**
1. The user says how much they paid the last time.
2. The system deduces how many installments are left (BR-ACC-040) and shows them with their interest.
3. The user agrees, and the system plans them (BR-ACC-041).

**Alternative and error flows**
- **A1 — They do not know it:** the card is saved, and all it owes is without installments until the user says it.
- **A2 — This month was already paid:** the first installment is that of the following month.
- **A3 — Several purchases or cash advances:** the user says each one apart, with what is left of it and what is paid each month or how many installments are left. What is not said is owed without installments.
- **A4 — A purchase recorded in one installment:** the user says in how many it is paid now, and the purchase says that number.
- **A5 — Taken back:** while none of its installments was paid, it is owed without installments again.
- **A6 — A payment that is not enough, an amount above what is owed without installments, or a number out of range** (BR-ACC-040, BR-ACC-041): nothing changes.
- **A7 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).

**Postconditions**
- The balance of the card does not change.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01 to what is owed without installments; of a purchase, also up to its amount | all of it | BR-ACC-041 |
| last payment | money | this or the number of installments | covers the interest of a month and needs 60 months at most | none | BR-ACC-040 |
| installments left | integer | this or the last payment | 1–60 | none | BR-ACC-041 |
| kind | enum | no | purchase, cash advance | purchase | BR-ACC-041 |
| monthly rate | percentage | no | 0–100 with up to 4 decimals | that of the card for its kind | BR-ACC-041 |
| this month was already paid | yes/no | no | — | no | BR-ACC-041 |
| name | text | no | 1–30 characters | none | BR-ACC-041 |

**Acceptance criteria**

The card of these criteria is "Visa", at 2 % a month for purchases and 2.5 % for cash advances, cut on day 15 and paid on day 5. Today is 2026-12-20.

- **AC-ACC-038-01 — From the last payment (BR-ACC-040)**
  Given a new "Visa" that owes 449,129.25
  When the user says that they paid 50,000.00 the last time
  Then 10 installments of 50,000.00 are left, from 2027-01-05 to 2027-10-05, with 50,870.75 of interest; once saved, the card owes 449,129.25, its minimum payment is 50,000.00, and the interest expected is 50,870.75 with nothing paid
- **AC-ACC-038-02 — Left for later (A1)**
  Given that card saved without saying it, whose minimum payment is 449,129.25
  When the user says it another day
  Then it has the same installments as in AC-ACC-038-01
- **AC-ACC-038-03 — The last one takes what is left (BR-ACC-040)**
  Given a debt of 549,129.25
  When the last payment was 54,245.16
  Then 12 installments are left, 11 of 54,245.16 and one of 23,132.88, with 70,700.39 of interest
- **AC-ACC-038-04 — Less than a tenth of an installment (BR-ACC-040)**
  Given a debt of 449,129.25
  When the last payment was 49,800.00
  Then 10 installments are left, the last one of 51,989.95
- **AC-ACC-038-05 — This month was already paid (A2)**
  Given the card of AC-ACC-038-01
  When the user says that the payment of January was already made
  Then the 10 installments go from 2027-02-05 to 2027-11-05
- **AC-ACC-038-06 — A payment that is not enough (BR-ACC-040)**
  Given a debt of 1,000,000.00
  When the last payment was 20,000.00, or 24,000.00
  Then the first is refused because it only covers the interest, and the second because it needs more than 60 installments; with 28,800.00 there are 60
- **AC-ACC-038-07 — Paid whole in the next payment (BR-ACC-040)**
  Given a debt of 100,000.00
  When the last payment was 300,000.00
  Then nothing is put in installments and the minimum payment is 100,000.00
- **AC-ACC-038-08 — Several debts (A3)**
  Given "Visa" that owes 649,129.25
  When the user says that 449,129.25 are paid with 50,000.00 a month and 100,000.00 are a cash advance with 36 installments left
  Then the minimum payment is 154,245.16 and the next one 54,245.16; 100,000.00 are without installments and the interest expected is 103,696.34
- **AC-ACC-038-09 — More than what has no installments (BR-ACC-041)**
  Given the card of AC-ACC-038-08, with 100,000.00 left without installments
  When the user puts 100,000.01 in installments, or 100,000.00 in 0 or 61
  Then it is refused and nothing changes
- **AC-ACC-038-10 — A card whose installments go down (BR-ACC-040, BR-ACC-037)**
  Given a card at 2 % a month whose installments go down, that owes 900,000.00
  When the last payment was 120,000.00
  Then 9 installments are left, of 118,000.00, 116,000.00 and so on, each with 100,000.00 of principal, and 90,000.00 of interest
- **AC-ACC-038-11 — A purchase recorded in one installment (A4)**
  Given "Visa" with a laptop paid with 50,000.00 a month and a purchase of 100,000.00 in one installment of 2026-12-14
  When the user puts that purchase in 4 installments
  Then the minimum payment goes from 150,000.00 to 76,262.38, the purchase says 4 installments, and its amount and the balance do not change
- **AC-ACC-038-12 — Taken back (A5)**
  Given the cash advance of AC-ACC-038-08
  When the user takes it back
  Then 200,000.00 are owed without installments; with one of its installments paid it is refused
- **AC-ACC-038-13 — A card without transactions changes its debt (BR-ACC-041, BR-ACC-008)**
  Given the card of AC-ACC-038-01, without transactions
  When the user changes its name, and then what it owes
  Then the first change keeps its installments and the second takes them back
- **AC-ACC-038-14 — Another rate (BR-ACC-041)**
  Given "Visa" that owes 800,000.00 which came from another bank at 1.2 % a month
  When the user puts them in 24 installments with that rate
  Then each installment is 38,561.65 but the last one, 38,561.70, and the interest is 125,479.65
- **AC-ACC-038-15 — Editing a purchase that was put in installments (BR-ACC-013)**
  Given "Visa" and its latest purchase, of 100,000.00 on 2026-10-16, put in 4 installments on 2026-12-20, the first of 2027-01-05
  When the user edits its note, and then its amount to 200,000.00
  Then the first change keeps its installments and the second calculates them again as those of a purchase of 2026-10-16, the first of 2026-12-05
- **AC-ACC-038-16 — More than what the last statement has (BR-ACC-038, BR-ACC-041)**
  Given the "Visa" of FR-ACC-035 on 2026-12-20, where 100,000.00 were bought in one installment on 2026-12-14 and 80,000.00 on 2026-12-18
  When the user puts 120,000.00 of what has no installments in 4 without interest
  Then the minimum payment is 80,000.00 until 2027-01-05 and the next one 140,000.00: the 60,000.00 that are left without installments are of the last purchase
- **AC-ACC-038-17 — A new card, used the same month (BR-ACC-038, BR-ACC-034)**
  Given a card created on 2026-12-20, cut on day 15 and paid on day 5, with a debt of 500,000.00 that the user put in 10 installments without interest that day
  When 80,000.00 are bought in one installment on 2026-12-21, and 50,000.00 are transferred to it on 2026-12-28
  Then the first time the minimum payment is 50,000.00 until 2027-01-05 and the next one 130,000.00; and the second, 130,000.00 until 2027-02-05

**Edge cases**
- A card without its days: the first installment falls due one month after today, and nothing is asked about this month.
- A purchase put in installments and refunded later lowers its own installments (BR-TRX-031).
- The interest paid before that day is not known and is not part of any figure.

**Traceability:** FR-ACC-038 · BR-ACC-040, BR-ACC-041, BR-ACC-028, BR-ACC-013, BR-ACC-037, BR-ACC-038 · DEC-297, DEC-305

### FR-ACC-039 — Other installments for what a credit card has in them

**Description:** Banks let their customers pay a purchase in more or fewer installments after making it. What was already charged does not change; the rest is calculated again.

**Actor:** user · **Trigger:** changing the installments of a purchase, a cash advance or another part of the debt of a credit card

**Preconditions**
- The account is an enabled credit card of the user, and the plan has something that no closed statement has charged yet (BR-ACC-042).

**Main flow**
1. The user says in how many installments the rest is paid.
2. The system shows how much each one is, how much more or less interest there is, and how the next payments of the card change.
3. The user agrees, and the system plans them (BR-ACC-042).

**Alternative and error flows**
- **A1 — With interest, without it, or with another rate:** the user says it with the number or on its own; one free of interest that gets it takes the rate of the card unless the user gives another.
- **A2 — Something of it was already charged or is overdue:** it stays as it is, and the user is told.
- **A3 — Without installments:** while none was charged or paid, a single installment without interest leaves it without installments (BR-ACC-041).
- **A4 — Nothing left to change, a number or a rate out of range** (BR-ACC-042): nothing changes.
- **A5 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).

**Postconditions**
- The balance of the card does not change.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| installments left | integer | yes | 1–60 | those left to change | BR-ACC-042 |
| with interest | yes/no | yes | — | as it is now | BR-ACC-042 |
| monthly rate | percentage | no | 0–100 with up to 4 decimals | the one it has or, without one, that of the card for its kind | BR-ACC-042 |

**Acceptance criteria**

The card of these criteria is "Visa", at 2 % a month for purchases and 2.5 % for cash advances, cut on day 15 and paid on day 5. "Laptop" is a purchase of 528,767.06 of 2026-10-10 in 12 installments of 50,000.00; those of November and December were paid, so 449,129.25 are owed in 10, with 50,870.75 of interest. Today is 2026-12-14 unless it says otherwise.

- **AC-ACC-039-01 — More installments (BR-ACC-042)**
  Given "Laptop"
  When the user changes it to 20 installments
  Then 19 are of 27,467.27 and the last one of 27,467.29, from 2027-01-05 to 2028-08-05; their interest is 100,216.17, which is 49,345.42 more; the card owes the same and its next payment goes from 50,000.00 to 27,467.27
- **AC-ACC-039-02 — Fewer installments (BR-ACC-042)**
  Given "Laptop"
  When the user changes it to 5 installments, or to 1
  Then 4 are of 95,286.54 and the last one of 95,286.55, with 27,303.46 of interest, 23,567.29 less; or the only one is of 458,111.84, with 8,982.59
- **AC-ACC-039-03 — What was already charged stays (A2)**
  Given today is 2026-12-20, and the statement of 2026-12-15 has the installment of 2027-01-05
  When the user changes "Laptop" to 20 installments
  Then that one is still of 50,000.00, and from 2027-02-05 there are 19 of 24,958.78 and one of 24,958.80; the interest expected is 120,408.56 and the purchase still says 12 installments
- **AC-ACC-039-04 — A purchase free of interest that gets it (A1)**
  Given a purchase of 400,000.00 of 2026-12-14 in 4 installments free of interest
  When the user changes it to 12 installments with interest
  Then 11 are of 37,823.84 and the last one of 37,823.82, with 53,886.06 of interest, and the purchase says 12 installments with interest
- **AC-ACC-039-05 — The bank starts to charge interest (A1)**
  Given that purchase
  When the user only says that it has interest
  Then its 4 installments are of 105,049.50, with 20,198.00 of interest
- **AC-ACC-039-06 — Another rate, or none (A1)**
  Given "Laptop"
  When the user changes its rate to 1.2 % a month, or takes its interest away, with its 10 installments
  Then 9 are of 47,930.20 and the last one of 47,930.24, with 30,172.79 of interest; or 9 are of 44,912.93 and the last one of 44,912.88, without interest
- **AC-ACC-039-07 — Interest that was waiting (BR-ACC-042, BR-ACC-037)**
  Given "Visa" charges the first payment without interest, a purchase of 600,000.00 of 2026-11-20 in 6 installments, and another one like it of 2026-10-20 whose first installment, of 95,115.49, was paid
  When the user changes each one to 12 installments
  Then those of the first are of 44,735.76, 68,735.76 and 56,735.76 from then on; those of the second are of 59,741.68 and 47,741.68 from then on
- **AC-ACC-039-08 — Installments that go down (BR-ACC-042, BR-ACC-037)**
  Given a card at 2 % a month whose installments go down, and a purchase of 600,000.00 of 2026-10-20 in 6 installments whose first one, of 112,000.00, was paid
  When the user changes it to 10 installments
  Then they are of 60,000.00, 59,000.00 and so on until 51,000.00, with 55,000.00 of interest
- **AC-ACC-039-09 — After a payment ahead (BR-ACC-042, BR-ACC-029)**
  Given "Laptop" bought on 2026-09-10, with those of October to December paid, and 100,000.00 paid ahead to lower the installments, which left 9 of 37,748.46
  When the user changes it to 20 installments, and then deletes that payment
  Then there are 20 of 18,843.11, with 68,750.36 of interest, and then 19 of 24,958.78 and one of 24,958.80
- **AC-ACC-039-10 — Something overdue (A2)**
  Given "Laptop" with only the installment of November paid
  When the user changes it to 20 installments
  Then that of 2026-12-05 is still of 50,000.00 and overdue, and the others are those of AC-ACC-039-01
- **AC-ACC-039-11 — Nothing left to change (A4)**
  Given today is 2026-12-20, and a purchase of 100,000.00 of 2026-10-20 in 2 installments with the first one paid
  When the user changes it to 6 installments
  Then it is refused, because the one left is already in the statement of 2026-12-15
- **AC-ACC-039-12 — Out of range (A4)**
  Given "Laptop"
  When the user says 0 or 61 installments, or a monthly rate of 100.5 %
  Then it is refused and nothing changes
- **AC-ACC-039-13 — Without installments (A3)**
  Given the purchase of AC-ACC-039-04
  When the user changes it to 1 installment without interest
  Then the purchase says 1 installment, 400,000.00 are owed without installments, and it has nothing planned
- **AC-ACC-039-14 — A card without its days (BR-ACC-042)**
  Given a card without its days and a purchase of 300,000.00 of 2026-11-30 in 3 installments free of interest, of 2026-12-30, 2027-01-30 and 2027-02-28
  When the user changes it to 5 installments
  Then they are of 60,000.00, and the two added fall due on 2027-03-30 and 2027-04-30
- **AC-ACC-039-15 — A cash advance, or another part of the debt (BR-ACC-042)**
  Given "Visa" with 449,129.25 that it already owed, put in 10 installments of 50,000.00, and a cash advance of 100,000.00 in 36
  When the user changes the first to 20 installments and the second to 12
  Then the first are those of AC-ACC-039-01, and the second are 11 of 9,748.71 and one of 9,748.73, with 16,984.54 of interest instead of 52,825.59
- **AC-ACC-039-16 — Without a connection (A5)**
  Given "Laptop" on a device without a connection
  When the user changes it to 20 installments and the connection returns
  Then the device had them at once, and the server has the same ones

**Edge cases**
- With the same number and rate, nothing changes.
- An installment due today in a card without its days is not overdue, so it changes.
- A purchase whose installments were changed keeps them when only its note, category or tags are edited (BR-ACC-013).
- The installments of a loan, a mortgage or a bank loan are not changed here.

**Traceability:** FR-ACC-039 · BR-ACC-042, BR-ACC-041, BR-ACC-013, BR-ACC-037, BR-ACC-034, BR-ACC-029 · DEC-298

### FR-ACC-040 — All the debt of a credit card in a new term

**Description:** Banks let a customer extend the term of a credit card: everything it owes is paid in a new number of installments, with the average of the rates it had. The next payment goes down and the interest usually goes up.

**Actor:** user · **Trigger:** putting everything that a credit card owes in a new term

**Preconditions**
- The account is an enabled credit card of the user that owes something.

**Main flow**
1. The user says in how many installments everything is paid.
2. The system shows the average rate, how much is paid each month, how much more or less interest there is, and how the next payments of the card change.
3. The user agrees, and the system plans it (BR-ACC-043).

**Alternative and error flows**
- **A1 — The bank gave another rate:** the user says it, and it is that of everything.
- **A2 — Something was already charged or is overdue:** it enters too, and the interest charged and not paid goes with the first installment.
- **A3 — Something without installments:** it becomes one more part of the debt in them (BR-ACC-041), and what was bought in one installment still says so.
- **A4 — The card owes nothing, or a number or a rate out of range** (BR-ACC-043): nothing changes.
- **A5 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).

**Postconditions**
- The balance of the card does not change, and nothing is owed without installments.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| installments | integer | yes | 2–60 | — | BR-ACC-043 |
| monthly rate | percentage | no | 0–100 with up to 4 decimals | the average of what is owed | BR-ACC-043 |

**Acceptance criteria**

The card and "Laptop" are those of FR-ACC-039: 449,129.25 owed at 2 % a month in 10 installments of 50,000.00. Today is 2026-12-14 unless it says otherwise.

- **AC-ACC-040-01 — One rate and one term for everything (BR-ACC-043)**
  Given "Visa" with a purchase of 600,000.00 in 6 installments, another one like it free of interest and a cash advance of 400,000.00 in 36, all of today
  When the user puts everything in 36 installments
  Then the rate is 1.375 %; the first 35 payments are of 56,647.01, from 2027-01-05: 21,242.63 of each purchase and 14,161.75 of the cash advance; the interest is 439,292.41, which is 185,296.76 more; the next payment goes from 224,096.12 to 56,647.01; and both purchases say 36 installments with interest
- **AC-ACC-040-02 — What had no installments (A3)**
  Given "Laptop", a cash advance of 100,000.00 of today in 36 installments and a purchase of 100,000.00 of today in one
  When the user puts everything in 36 installments
  Then the rate is 2.0770262625 % and 25,783.29 are paid each month: 17,839.33, 3,971.98 and 3,971.98; the interest is 279,069.15; nothing is owed without installments; the purchase of 100,000.00 still says one installment, and "Laptop" 12
- **AC-ACC-040-03 — Only one purchase (BR-ACC-043)**
  Given "Laptop"
  When the user puts everything in 36 installments
  Then 35 are of 17,620.62 and the last one of 17,620.69, with 185,213.14 of interest, which is 134,342.39 more, and the card owes the same
- **AC-ACC-040-04 — What was charged and is overdue (A2)**
  Given today is 2026-12-20 and "Laptop" with only the installment of November paid, so that of 2026-12-05 is overdue with 9,786.85 of interest and that of 2027-01-05 is in the last closed statement
  When the user puts everything in 24 installments
  Then nothing is overdue, the 489,342.40 owed are paid from 2027-01-05, the first installment is of 35,658.92 and those after it of 25,872.07, with 141,374.14 of interest
- **AC-ACC-040-05 — Another rate, or none (A1)**
  Given "Laptop"
  When the user puts everything in 24 installments at 1.2 % a month, or without interest
  Then 23 are of 21,648.96 and the last one of 21,648.90, with 70,445.73 of interest; or 23 are of 18,713.72 and the last one of 18,713.69
- **AC-ACC-040-06 — Free of interest stays so (BR-ACC-043)**
  Given a card that only owes a purchase of 600,000.00 of today in 6 installments free of interest
  When the user puts everything in 12 installments
  Then they are of 50,000.00 without interest, and the purchase says 12 installments free of interest
- **AC-ACC-040-07 — Bought after the last cut (BR-ACC-043)**
  Given today is 2026-12-20, "Laptop" and a purchase of 120,000.00 of 2026-12-18 in one installment
  When the user puts everything in 12 installments
  Then 42,469.48 are paid on 2027-01-05, 53,816.63 each month from 2027-02-05 and 11,347.18 on 2028-01-05
- **AC-ACC-040-08 — After a payment ahead (BR-ACC-043, BR-ACC-029)**
  Given "Laptop" bought on 2026-09-10, with those of October to December paid, and 100,000.00 paid ahead
  When the user puts everything in 24 installments, and then deletes that payment
  Then there are 24 of 16,290.21, but for the last one of 16,290.25, and then 24 of 21,577.32, but for the last one of 21,577.36
- **AC-ACC-040-09 — Interest that was waiting, and installments that go down (BR-ACC-043, BR-ACC-037)**
  Given a purchase of 600,000.00 of 2026-10-20 in 6 installments with the first one paid, on a card that charges the first payment without interest, and one like it on a card whose installments go down
  When the user puts everything of the first card in 12 installments and everything of the second one in 10
  Then those of the first are of 59,741.68 and 47,741.68 from then on, and those of the second of 60,000.00, 59,000.00 and so on until 51,000.00
- **AC-ACC-040-10 — A card without its days (BR-ACC-043)**
  Given a card without its days, with a purchase of 300,000.00 of 2026-11-30 in 3 installments free of interest and another one of 60,000.00 of 2026-12-10 in one
  When the user puts everything in 6 installments without interest
  Then those of the first are of 50,000.00, on 2026-12-30, 2027-01-30, 2027-02-28 and so on until 2027-05-30, and those of the second of 10,000.00, from 2027-01-14
- **AC-ACC-040-11 — Refused (A4)**
  Given "Laptop", and a card that owes nothing
  When the user says 1 or 61 installments, or a monthly rate of 100.5 %, for the first, or 12 installments for the second
  Then it is refused and nothing changes
- **AC-ACC-040-12 — Without a connection (A5)**
  Given the card of AC-ACC-040-02 on a device without a connection
  When the user puts everything in 36 installments, pays one of them and the connection returns
  Then the device had them at once, and the server has the same ones

**Edge cases**
- What was paid to the card beyond what it owes without installments still covers the first ones (BR-ACC-038).
- A purchase recorded afterwards has the rate of the card and its own installments.
- Each plan can still be changed on its own (FR-ACC-039).

**Traceability:** FR-ACC-040 · BR-ACC-043, BR-ACC-041, BR-ACC-037, BR-ACC-034, BR-ACC-029, BR-ACC-028, BR-ACC-013 · DEC-299

### FR-ACC-041 — Another rate or other days for what a credit card owes

**Description:** Banks change the rate of their cards, and some of them charge the new one on all the debt; they also let a customer choose other cut-off and payment days. What the card already has in installments follows the change, except for what a statement already charged.

**Actor:** user · **Trigger:** changing the rate, that of cash advances, or the cut-off and payment days of a credit card

**Preconditions**
- The account is an enabled credit card of the user with something pending in installments.

**Main flow**
1. The user changes the rate, the days or both (FR-ACC-009, FR-ACC-030).
2. When the rate changed, the system asks what the new one is for: only what is recorded from now on, which it proposes, or also what is already owed; for the second one it shows how much more or less interest there is and how the next payments of the card change.
3. When the days changed, the system says on which day the installments left are paid, and from which date.
4. The user confirms, and the system saves the card and plans them again (BR-ACC-015, BR-ACC-034).

**Alternative and error flows**
- **A1 — Only what is new:** what is owed keeps its rate, and what is recorded from then on has the new one.
- **A2 — Something was already charged:** it keeps its amount and its date.
- **A3 — The card had no days:** each installment falls due as if it had always had them.
- **A4 — The days are taken away:** the installments keep their dates.
- **A5 — Nothing in installments follows the change:** the system only asks to confirm it.
- **A6 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).

**Postconditions**
- Neither the balance of the card nor what was paid changes.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| the new rate, also for what is owed | yes or no | no | — | no | BR-ACC-015 |

**Acceptance criteria**

The card and "Laptop" are those of FR-ACC-039: 449,129.25 owed at 2 % a month in 10 installments of 50,000.00, on a card cut on day 15 and paid on day 5. Today is 2026-12-14 unless it says otherwise.

- **AC-ACC-041-01 — Also what is owed (BR-ACC-015)**
  Given "Laptop"
  When the user changes the rate of the card to 2.3 % a month, also for what they already owe
  Then 9 installments are of 50,788.03 and the last one of 50,788.06, on the same dates, with 7,880.33 more of interest, and the next payment goes from 50,000.00 to 50,788.03
- **AC-ACC-041-02 — Only what is new (A1)**
  Given "Laptop"
  When the user changes the rate of the card to 2.3 % a month only for what is new, and buys something of 100,000.00 in 4 installments
  Then those of "Laptop" are the same, and those of the purchase are 3 of 26,453.84 and one of 26,453.85
- **AC-ACC-041-03 — What was charged stays (A2)**
  Given today is 2026-12-20 and "Laptop", whose installment of 2027-01-05 is in the last closed statement
  When the user changes the rate of the card to 2.3 % a month, also for what they already owe
  Then that one is still of 50,000.00, the 8 after it are of 50,718.52 and the last one of 50,718.51, with 6,466.67 more of interest
- **AC-ACC-041-04 — Each one by its rate (BR-ACC-015)**
  Given "Laptop", a purchase of 100,000.00 at 1.2 % a month, another one free of interest and a cash advance of 100,000.00 in 36 installments at 2.5 %, all three of today
  When the user changes the rate of purchases to 2.3 %, and then that of cash advances to 2.8 %, both also for what they already owe
  Then the first time only "Laptop" changes, and the second one only the cash advance, whose installments go from 4,245.16 to 4,444.72
- **AC-ACC-041-05 — After a payment ahead (BR-ACC-015, BR-ACC-029)**
  Given "Laptop" with 100,000.00 paid ahead, which left 8 installments
  When the user changes the rate of the card to 2.3 % a month, also for what they already owe, and then deletes that payment
  Then there are 7 of 48,277.78 and one of 48,277.75, and then 9 of 50,788.03 and one of 50,788.06
- **AC-ACC-041-06 — Other days (BR-ACC-034)**
  Given "Laptop"
  When the card is cut on day 25 and paid on day 10 from 2026-12-20 on, or from 2026-12-14 on, before the installment of 2027-01-05 is charged
  Then the first time that installment stays and the others fall due on 2027-02-10, 2027-03-10 and so on until 2027-10-10, and the second time they do from 2027-01-10, always with the same amounts
- **AC-ACC-041-07 — A purchase not charged yet (BR-ACC-034)**
  Given today is 2026-12-20 and a purchase of 2026-12-18 in 6 installments, the first one due on 2027-02-05
  When the card is cut on day 25 and paid on day 10 from now on
  Then the first one falls due on 2027-01-10, as if it had been bought with those days
- **AC-ACC-041-08 — A new day that is already past (BR-ACC-034)**
  Given today is 2026-12-04 and a card cut on day 5 and paid on day 25, with a purchase of 2026-10-10 in 12 installments whose first one, of 2026-11-25, was paid
  When the card is cut on day 15 and paid on day 2 from now on
  Then the one of 2026-12-25 falls due on 2027-01-02, and the others once a month from then on
- **AC-ACC-041-09 — A card that had no days (A3)**
  Given today is 2026-12-20 and a card without its days, with a purchase of 2026-10-18 and another of 2026-10-10, both in 12 installments with the first one paid, so those of 2026-12-18 and 2026-12-10 are overdue
  When the user says that the card is cut on day 15 and paid on day 5
  Then those of the first purchase fall due from 2027-01-05 and none is overdue; in the second, that of 2026-12-10 is still overdue and the others fall due from 2027-01-05
- **AC-ACC-041-10 — Without its days (A4)**
  Given "Laptop"
  When the user takes away the days of the card
  Then its installments keep their dates
- **AC-ACC-041-11 — The rate and the days at once (BR-ACC-015, BR-ACC-034)**
  Given today is 2026-12-20 and "Laptop"
  When the card is cut on day 25, is paid on day 10 and has a rate of 2.3 % a month, also for what is already owed
  Then its installments have the amounts of AC-ACC-041-03 and the first dates of AC-ACC-041-06
- **AC-ACC-041-12 — Without a connection (A6)**
  Given "Laptop" on a device without a connection
  When the user changes the rate and the days of the card, also for what they already owe, pays the next installment and the connection returns
  Then the device had the new ones at once, and the server has the same ones
- **AC-ACC-041-13 — Nothing follows the change (A5)**
  Given a card with nothing in installments, and another with only a purchase free of interest
  When the user changes the rate of each one
  Then the system does not ask what the new rate is for
- **AC-ACC-041-14 — Bought in one installment before the change (BR-ACC-034, BR-ACC-038)**
  Given today is 2026-12-20, "Laptop" and a purchase of 100,000.00 in one installment of 2026-11-20
  When the card is cut on day 25 and paid on day 10 from now on
  Then the minimum payment is 150,000.00 and nothing is late: the installment already charged is due on 2027-01-05 and the purchase on 2027-01-10, not on 2026-12-10

**Edge cases**
- A plan that got the average rate of a new term (BR-ACC-043) has a rate of its own.
- The day of the cut alone can change: the installments keep their dates, but for a purchase that the new cut leaves in another statement.
- An installment paid out of order keeps its month, and no other one goes to it.

**Traceability:** FR-ACC-041 · BR-ACC-015, BR-ACC-034, BR-ACC-042, BR-ACC-038, BR-ACC-029 · DEC-300, DEC-305

### FR-ACC-042 — Pay a credit card

**Description:** A credit card is paid as in the bank: one payment for everything it asks for. The user can also pay everything that is owed, or more or less than what is asked for, and sees before confirming what each amount changes.

**Actor:** user · **Trigger:** asking to pay a credit card, or accepting it from a transfer to it or from one of its installments

**Preconditions**
- The account is an enabled credit card of the user that has something to pay (BR-ACC-038).

**Main flow**
1. The system proposes the minimum payment, with what the user said of its statement (BR-ACC-047), and the account that pays it (BR-ACC-028), and offers everything that is owed today.
2. The user changes what they need. When the amount is above what is asked for, they can say whether to finish sooner, which is what the system proposes, or to pay less each month, and which debt goes down first.
3. The system shows how the next payments of the card change and the interest that is saved (BR-ACC-044).
4. The user confirms, and the system records the payment (BR-ACC-045).

**Alternative and error flows**
- **A1 — Everything that is owed today:** the installments that are left have no more interest, and none stays pending.
- **A2 — The closed statements were already paid:** the next payment is made in advance with its exact amount, and any other amount lowers the debt.
- **A3 — A single debt can go down:** the system does not ask which one.
- **A4 — More than everything that is owed:** what is left over stays in favor of the user.
- **A5 — An account in another currency:** the system shows what leaves it for the card and for the interest (BR-PLN-010).
- **A6 — Not enough balance** (BR-ACC-004): nothing is recorded.
- **A7 — What the card asked for changed meanwhile, on another device:** nothing is recorded, and the user is told.
- **A8 — Deleting it:** while everything it recorded is the latest of its accounts, all of it returns to how it was (BR-ACC-045).
- **A9 — Without a connection:** it is recorded on the device and uploaded later (BR-XCT-008); when the account that pays is a joint one, it needs a connection.
- **A10 — Below what the closed statements ask for:** the system shows what is missing, which is still asked for (BR-ACC-044).
- **A11 — The bank asked for another amount:** the user says so, the system shows what the difference is taken for (BR-ACC-046) and records that amount.
- **A12 — A difference that cannot be interest:** nothing is recorded, and the user is told that something may not be recorded yet.
- **A13 — The amount shows how the bank charges:** the system proposes it (FR-ACC-044).
- **A14 — A transfer to a card that has installments:** the system says that it does not pay them and offers to pay the card, with the account that was given and the amount, when it is in the currency of the card. The user can also record the transfer, which changes no installment (BR-ACC-029).
- **A15 — One of its installments:** the system offers to pay the whole card instead.

**Postconditions**
- The card owes less by the amount paid minus the interest, and the expenses change only by the interest.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money, in the currency of the card | yes | 0.01–999,999,999.00 | the minimum payment | BR-ACC-044 |
| choice | fewer or lower installments | only when something is paid ahead | — | fewer | BR-ACC-029 |
| debt that goes down first | reference to a plan, or what is owed without installments | no | — | the one with the highest rate | BR-ACC-044 |
| what the bank charged | more or less interest, or only that of a debt | no | the limits of BR-ACC-046 | what was calculated | BR-ACC-046 |
| account that pays | reference | yes | an enabled account that is not a debt account | the one of BR-ACC-028 | BR-ACC-045 |

**Acceptance criteria**

The card is that of FR-ACC-035: "Visa", at 2 % a month for purchases and 2.5 % for cash advances, cut on day 15 and paid on day 5, with a laptop that has 10 installments of 50,000.00 left and 449,129.25 of principal. "Checking" has 1,000,000.00. Today is 2026-12-20 unless it says otherwise.

- **AC-ACC-042-01 — What it asks for (BR-ACC-044, BR-ACC-045)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-14
  When the user pays the 150,000.00 that are proposed, from "Checking"
  Then a transfer of 141,017.41 to "Visa" and an expense of 8,982.59 in "Loans, interest" are recorded; "Checking" has 850,000.00, "Visa" owes 408,111.84 and its next payment is 50,000.00, until 2027-02-05
- **AC-ACC-042-02 — Several debts in one payment (BR-ACC-044)**
  Given that card with a cash advance of 100,000.00 in 36 installments besides, of 2026-12-14
  When the user pays the 154,245.16 that are proposed
  Then the transfer is of 142,762.57 and the expense of 11,482.59, and the installments of 2027-01-05 of the laptop and of the advance are paid
- **AC-ACC-042-03 — Everything today (A1)**
  Given "Visa", where 30,000.00 were bought in one installment on 2026-12-16
  When the user pays everything that is owed today, 488,111.84
  Then 41,888.16 of interest are saved, "Visa" owes nothing, no installment is pending and every figure of what it costs is 0
- **AC-ACC-042-04 — More, to finish sooner (BR-ACC-044, BR-ACC-029)**
  Given "Visa"
  When the user pays 150,000.00
  Then 100,000.00 are paid ahead: 7 installments are left instead of 9, the last one of 32,209.50, 17,790.50 of interest are saved and the next payment is still 50,000.00
- **AC-ACC-042-05 — More, to pay less each month (BR-ACC-044, BR-ACC-029)**
  Given "Visa"
  When the user pays 150,000.00 with lower installments
  Then 9 are left, of 37,748.46 but the last one, and 10,263.88 of interest are saved
- **AC-ACC-042-06 — The highest rate first (BR-ACC-044)**
  Given "Visa" with a cash advance of 100,000.00 in 36 installments, of 2026-12-14
  When the user pays 204,245.16, which are 150,000.00 more than what is asked for
  Then the 98,254.84 left of the advance are paid and 51,745.16 go to the laptop, which has 8 installments left, the last one of 38,391.90; 60,188.53 of interest are saved
- **AC-ACC-042-07 — The debt the user says (BR-ACC-044)**
  Given that card
  When the user pays the same amount and says that the laptop goes down
  Then the laptop has 6 installments left, the last one of 25,269.81, the advance keeps its 35, and 24,730.19 of interest are saved
- **AC-ACC-042-08 — Equal rates (BR-ACC-044)**
  Given "Visa" with a purchase of 100,000.00 in 3 installments, of 2026-12-14
  When the user pays 50,000.00 more than what is asked for
  Then they go to the laptop, which ends later and saves more
- **AC-ACC-042-09 — What has no installments (BR-ACC-044)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-16
  When the user pays 150,000.00, and when they do it saying that what has no installments goes down
  Then the first time the next payment is 150,000.00, and the second one 50,000.00; with a debt free of interest instead of the laptop, what has no installments goes first without saying it
- **AC-ACC-042-10 — The first payment without interest (BR-ACC-044, BR-ACC-013)**
  Given a purchase of 600,000.00 in 6 installments of a card whose first payment has no interest
  When the user pays everything today, and when they do it after paying the first installment
  Then the first time it is 600,000.00, without any interest, and the second one 516,884.51, 12,000.00 of them the interest that was waiting
- **AC-ACC-042-11 — Something overdue (BR-ACC-044)**
  Given "Visa", whose installment of January was not paid, on 2027-01-20
  When the user pays the 100,000.00 that are proposed
  Then the transfer is of 82,855.17 and the expense of 17,144.83, both installments are paid and "Visa" owes 366,274.08
- **AC-ACC-042-12 — The statement was already paid (A2)**
  Given "Visa", whose installment of January was paid on 2026-12-20
  When the user pays 50,000.00 again, and when they pay 100,000.00 instead
  Then the first time the installment of February is paid, with 8,162.24 of interest; the second one nothing is paid in interest, "Visa" owes 308,111.84 and the installment of February is still pending
- **AC-ACC-042-13 — Money in favor (BR-ACC-044, BR-ACC-045)**
  Given "Visa" after a transfer of 30,000.00 to it, and after one of 45,000.00
  When the user pays the 20,000.00, or the 5,000.00, that are proposed
  Then the first time the transfer is of 11,017.41 and the expense of 8,982.59; the second one there is no transfer, and the interest is an expense of 5,000.00 from "Checking" and another of 3,982.59 on "Visa"; both times it owes 408,111.84
- **AC-ACC-042-14 — The handling fee (BR-ACC-045)**
  Given "Visa" with a handling fee of 20,000.00 charged on 2026-12-12 and not recorded yet
  When the user pays the 70,000.00 that are proposed, and later records the charge
  Then the next payment is 50,000.00 before and after recording it, and at the end "Visa" owes 408,111.84
- **AC-ACC-042-15 — From another currency (A5)**
  Given "Dollars" in USD, at 4,000.00 COP for each one
  When the user pays the 50,000.00 that "Visa" asks for from "Dollars"
  Then 10.25 USD leave it for the card and 2.25 for the interest, and "Visa" owes 408,111.84
- **AC-ACC-042-16 — More than everything (A4)**
  Given "Visa"
  When the user pays 500,000.00
  Then nothing is pending and 41,888.16 are in favor of the user
- **AC-ACC-042-17 — Deleting it (A8, BR-ACC-045)**
  Given a payment that covered an installment of two debts and lowered both
  When the user deletes one of its transactions
  Then all of them are deleted, and the balances, the installments and what the card costs are those from before it; when a later transaction touches one of the accounts, nothing is deleted
- **AC-ACC-042-18 — What is not recorded (A6, A7)**
  Given "Visa"
  When the user pays more than what "Checking" has, or what it asked for before another device recorded a purchase
  Then nothing is recorded, and nothing of the card changes
- **AC-ACC-042-19 — Without a connection (A9, BR-XCT-008)**
  Given a device without a connection
  When the user pays "Visa", records a purchase with it and the connection returns
  Then the device had the new figures at once, and the server has the same ones
- **AC-ACC-042-20 — Seeing before paying**
  Given "Visa"
  When the user asks to pay it and gives other amounts
  Then the minimum payment and its account are proposed, and with each amount the system shows how the next payments change; with what is asked for nothing else is asked, and above it, what is paid ahead and what each choice saves
- **AC-ACC-042-21 — Less than what it asks for (A10, BR-ACC-044)**
  Given "Visa"
  When the user pays 30,000.00
  Then a transfer of 21,017.41 to "Visa" and an expense of 8,982.59 are recorded, and the installment of January is paid; 20,000.00 are still asked for until 2027-01-05, and 50,000.00 until 2027-02-05; "Visa" owes 428,111.84, 29,344.78 of interest are paid and the expected ones are still 71,232.94
- **AC-ACC-042-22 — What is missing goes with the next payment (BR-ACC-044, BR-ACC-038)**
  Given that payment of 30,000.00
  When the user pays the 70,000.00 that are proposed on 2027-01-20
  Then the expense is of 8,162.24, "Visa" owes 366,274.08 and its next payment is 50,000.00, until 2027-03-05
- **AC-ACC-042-23 — Not even the interest (BR-ACC-044)**
  Given "Visa"
  When the user pays 5,000.00, and later 10,000.00 more
  Then the first time only a transfer is recorded, the installment of January is still pending and 45,000.00 are asked for; the second one the expense is of 8,982.59, that installment is paid and 35,000.00 are asked for
- **AC-ACC-042-24 — Several debts and the handling fee (BR-ACC-044)**
  Given a card at those rates with a purchase of 600,000.00 in 6 installments, another one of 300,000.00 in one, a cash advance of 400,000.00 in 36 and a handling fee of 25,000.00 not recorded yet, which asks for 449,096.12
  When the user pays 200,000.00
  Then the expense is of 22,000.00 and the transfer of 178,000.00, an installment of the purchase and another of the advance are paid, 249,096.12 are still asked for and, once the next statement closes, 373,192.24
- **AC-ACC-042-25 — Less than what is overdue and what was charged later (BR-ACC-044)**
  Given "Visa", whose installment of January was not paid, on 2027-01-20
  When the user pays 50,000.00, and when they pay 60,000.00 instead
  Then the first time the installment of January is paid and that of February is still pending, with its 50,000.00; the second one both are paid and 40,000.00 are asked for until 2027-02-05
- **AC-ACC-042-26 — Deleting it (A8, BR-ACC-045)**
  Given that payment of 30,000.00
  When the user deletes it
  Then the installment of January is pending again with its 50,000.00, and "Visa" owes 449,129.25, all of it in installments
- **AC-ACC-042-27 — Seeing what is missing**
  Given "Visa"
  When the user gives 30,000.00
  Then the system shows that 20,000.00 are missing and how the next payments change
- **AC-ACC-042-28 — Something bought after the cut (BR-ACC-044, BR-ACC-034)**
  Given "Visa", with a purchase of 100,000.00 in one installment on 2026-12-16 and a charge of 20,000.00 of its handling fee of 2026-12-12, not recorded yet
  When the user pays the 70,000.00 that it asks for, and when they pay 5,000.00 instead
  Then the first time the next payment is 150,000.00, until 2027-02-05; the second one 65,000.00 are still asked for until 2027-01-05, and 150,000.00 until 2027-02-05
- **AC-ACC-042-29 — The bank charged more interest (A11, BR-ACC-046)**
  Given "Visa"
  When the user pays 52,000.00 and says that the bank asked for them
  Then the expense is of 10,982.59 and the transfer of 41,017.41; "Visa" owes 408,111.84 and its next payment is 50,000.00, until 2027-02-05; 31,344.78 of interest are paid and 73,232.94 are expected
- **AC-ACC-042-30 — The bank charged less interest (A11, BR-ACC-046)**
  Given "Visa"
  When the user pays 49,500.00 and says that the bank asked for them
  Then the expense is of 8,482.59 and the transfer of 41,017.41, nothing is missing, and 70,732.94 of interest are expected
- **AC-ACC-042-31 — The bank charged only the interest (A11, BR-ACC-046)**
  Given "Visa"
  When the user pays 8,982.59 and says that the bank asked for them
  Then only an expense is recorded; "Visa" still owes 449,129.25, in 10 installments of 50,000.00 from 2027-02-05 to 2027-11-05, and 80,215.53 of interest are expected
- **AC-ACC-042-32 — Late interest (A11, BR-ACC-046, BR-ACC-045)**
  Given "Visa", whose installment of January was not paid, on 2027-01-20
  When the user pays 100,410.17, which is what the bank asked for
  Then the transfer is of 82,855.17, the expense for interest of 17,144.83, and one of 410.17 for the late interest is recorded apart; "Visa" owes 366,274.08, its next payment is 50,000.00 and 71,232.94 of interest are still expected
- **AC-ACC-042-33 — More interest of several debts (BR-ACC-046)**
  Given "Visa" with a cash advance of 100,000.00 in 36 installments, of 2026-12-14, which asks for 54,245.16
  When the user pays 55,245.16 and says that the bank asked for them
  Then the installment of the laptop has 9,764.87 of interest and that of the advance 2,717.72
- **AC-ACC-042-34 — Only the interest of one debt (BR-ACC-046)**
  Given that card
  When the user pays 52,500.00 and says that the bank asked for them
  Then the expense is of 11,482.59 and the transfer of 41,017.41; the advance still owes 100,000.00, in 36 installments that end on 2030-01-05, and the laptop has 9 left
- **AC-ACC-042-35 — Everything, for what the bank says (BR-ACC-046)**
  Given "Visa", where everything that is owed today is 458,111.84
  When the user pays 459,000.00, and when they pay 457,500.00 instead, saying that the bank asked for them
  Then both times the transfer is of 449,129.25, nothing is owed and nothing is in favor of the user; the expense is of 9,870.75 the first time and of 8,370.75 the second one
- **AC-ACC-042-36 — Interest of what has no installments (BR-ACC-046)**
  Given a card at those rates where only 100,000.00 were bought, in one installment, on 2026-12-14
  When the user pays 102,000.00 and says that the bank asked for them
  Then the transfer is of 100,000.00 and the expense of 2,000.00, and every figure of what the card costs is 0
- **AC-ACC-042-37 — What cannot be interest (A12, BR-ACC-046)**
  Given "Visa"
  When the user pays 150,000.00 and says that the bank asked for them
  Then nothing is recorded, and the user is told that something may not be recorded; the most that is taken for what the bank charged is 63,473.87
- **AC-ACC-042-38 — Deleting it (A8, BR-ACC-045)**
  Given the payment of 52,000.00, that of 8,982.59 or that of 100,410.17
  When the user deletes one of its transactions
  Then all of them are deleted, and the installments return with their dates, 50,000.00 each, and what the card costs is what it was
- **AC-ACC-042-39 — From another currency (A5, BR-ACC-045)**
  Given "Dollars" in USD, at 4,000.00 COP for each one, on 2027-01-20
  When the user pays those 100,410.17 from "Dollars"
  Then 20.71 USD leave it for the card, 4.29 for the interest and 0.10 for the late interest
- **AC-ACC-042-40 — Saying why (BR-ACC-046)**
  Given "Visa"
  When the user gives 50,200.00, 52,000.00, 49,900.00, 30,000.00, 8,982.59 and 150,000.00
  Then the first and the third ones are taken for what the bank charged unless the user says otherwise; for each one that can be interest the system shows how much more or less it is, or that only the interest was charged, and for the last one, that something may not be recorded
- **AC-ACC-042-41 — Less than what is overdue without installments (BR-ACC-044, BR-ACC-038)**
  Given "Visa", where 100,000.00 were bought in one installment on 2026-12-14 and nothing was paid, on 2027-01-20
  When the user pays 120,000.00
  Then the installment of January is paid and the other 70,000.00 go to the purchase: 80,000.00 are asked for until 2027-02-05, 30,000.00 of them late
- **AC-ACC-042-42 — What is missing of something overdue (BR-ACC-044)**
  Given "Visa", whose installment of January was not paid, on 2027-01-20
  When the user pays 30,000.00, and later makes a transfer of 5,000.00 to it
  Then the first time that installment is paid and 70,000.00 are asked for until 2027-02-05, 20,000.00 of them late; and the second, 65,000.00, 15,000.00 of them late
- **AC-ACC-042-43 — From a transfer**
  Given "Visa" on 2026-12-20
  When the user starts a transfer of 80,000.00 from "Checking" to it and accepts to pay the card
  Then 80,000.00 from "Checking" are proposed, and once they confirm, the installment of January is paid, the other 30,000.00 lower the debt and no transfer is recorded apart
- **AC-ACC-042-44 — From one of its installments**
  Given "Visa", with 100,000.00 bought in one installment on 2026-12-14
  When the user is paying the installment of January of the laptop, of 50,000.00, and accepts to pay the whole card
  Then 150,000.00 are proposed, and once they confirm, that installment is paid and nothing else is asked for until 2027-02-05

**Edge cases**
- A card without its days has no closed statement: it asks for its minimum payment, and what is beyond it is paid ahead.
- A card with two payments charged, because its days changed (BR-ACC-034), covers both before anything is paid ahead.
- What was bought after the last cut stays for its own payment, unless the user says that it goes down.
- Paying in several parts what a card asks for leaves it as paying it at once.
- What is missing of an installment can be put in installments again, as anything owed without them (FR-ACC-038).
- With something overdue, a statement below what was calculated has less interest, never less of what is overdue.
- A debt with two installments in the payment cannot have been charged only its interest.
- Late interest that is paid in part is recorded for what was paid; the rest is still asked for when the user had said it before (BR-ACC-047), and otherwise comes in the next statement.

**Traceability:** FR-ACC-042 · BR-ACC-044, BR-ACC-045, BR-ACC-046, BR-ACC-047, BR-ACC-004, BR-ACC-013, BR-ACC-028, BR-ACC-029, BR-ACC-038, BR-PLN-010, BR-TRX-010 · DEC-301, DEC-302, DEC-303, DEC-304, DEC-305, DEC-308

### FR-ACC-043 — Say what the statement of a credit card asks for

**Description:** The statement of the bank arrives days before it is paid, and it can ask for something else than what was calculated. The user says how much it asks for, and until it is paid the card asks for that amount.

**Actor:** user · **Trigger:** changing the minimum payment of a credit card

**Preconditions**
- The account is an enabled credit card of the user with its days, whose last closed statement still asks for something (BR-ACC-034, BR-ACC-038).

**Main flow**
1. The system shows what the card asks for now.
2. The user gives what the statement asks for.
3. The system says what the difference with what was calculated is taken for (BR-ACC-046) and how the next payments of the card change.
4. The user confirms, and that amount is the minimum payment until it is paid or another statement closes (BR-ACC-047).

**Alternative and error flows**
- **A1 — Saying another one:** it takes the place of the one before.
- **A2 — Back to what was calculated:** the user takes away what they said, or gives the amount that was calculated.
- **A3 — It is paid in part:** what is left of it is still asked for.
- **A4 — A payment that used it is deleted:** the card asks for it again.
- **A5 — A difference that cannot be interest:** nothing changes, and the user is told that something may not be recorded yet.
- **A6 — What was calculated changed meanwhile, on another device:** nothing changes, and the user is told.
- **A7 — Without a connection:** it is saved on the device and uploaded later (BR-XCT-008).
- **A8 — The amount shows how the bank charges:** the system proposes it (FR-ACC-044).

**Postconditions**
- Neither the balance of the card nor any transaction changes.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| what the statement asks for | money, in the currency of the card | yes | the limits of BR-ACC-046 | what the card asks for now | BR-ACC-047 |

**Acceptance criteria**

The card is that of FR-ACC-042: "Visa", cut on day 15 and paid on day 5, which asks for 50,000.00 of a laptop with 10 installments left and 449,129.25 of principal. Today is 2026-12-20 unless it says otherwise.

- **AC-ACC-043-01 — The minimum payment (BR-ACC-047, BR-ACC-038)**
  Given "Visa"
  When the user says that its statement asks for 52,000.00
  Then its minimum payment is 52,000.00, until 2027-01-05, and the next one is still 50,000.00; "Visa" owes 449,129.25, 73,232.94 of interest are expected and 502,000.00 are left to pay in total
- **AC-ACC-043-02 — Paying it (BR-ACC-047, BR-ACC-045)**
  Given that statement of 52,000.00
  When the user pays the 52,000.00 that are proposed
  Then nothing else is asked, the expense is of 10,982.59 and the transfer of 41,017.41, and the next payment is 50,000.00, until 2027-02-05
- **AC-ACC-043-03 — A part of it (A3, BR-ACC-044)**
  Given that statement
  When the user pays 30,000.00, and later the 22,000.00 that are still asked for until 2027-01-05
  Then the first time the expense is of 10,982.59, the transfer of 19,017.41 and the installment of January is paid; the second one 22,000.00 are transferred and the next payment is 50,000.00
- **AC-ACC-043-04 — More than it (BR-ACC-044)**
  Given that statement
  When the user pays 152,000.00
  Then 100,000.00 are paid ahead: 7 installments are left, the last one of 32,209.50, and 17,790.50 of interest are saved
- **AC-ACC-043-05 — Not even its interest (A3, BR-ACC-044)**
  Given that statement
  When the user pays 5,000.00, and later 20,000.00 more
  Then the first time no installment is paid and 47,000.00 are asked for; the second one the expense is of 10,982.59 and 27,000.00 are asked for
- **AC-ACC-043-06 — Only the interest (BR-ACC-047, BR-ACC-046)**
  Given "Visa"
  When the user says that its statement asks for 8,982.59
  Then the minimum payment is 8,982.59 and the next one 50,000.00, the last installment falls due on 2027-11-05 and 80,215.53 of interest are expected
- **AC-ACC-043-07 — Late interest (BR-ACC-047, BR-ACC-046)**
  Given "Visa", whose installment of January was not paid, on 2027-01-20
  When the user says that its statement asks for 100,410.17, pays 200.00 and later the rest
  Then 410.17 of the minimum payment are late interest and 71,232.94 of interest are still expected; the first payment is an expense of 200.00 for late interest and leaves 100,210.17 asked for; the second one has 82,855.17 for the card, 17,144.83 of interest and 210.17 of late interest
- **AC-ACC-043-08 — Overdue after saying it (BR-ACC-047)**
  Given that statement of 52,000.00, which was not paid on time
  When the user pays 52,300.00 on 2027-01-08, which is what the bank asks for then
  Then the expense for interest is of 10,982.59, and only 300.00 are late interest
- **AC-ACC-043-09 — Everything that is owed (BR-ACC-044)**
  Given that statement of 52,000.00
  When the user pays everything that is owed today
  Then it is 460,111.84, 10,982.59 of them interest, and "Visa" owes nothing
- **AC-ACC-043-10 — The next statement (BR-ACC-047)**
  Given that statement of 52,000.00, which was not paid
  When it is 2027-01-15, and when it is 2027-01-16
  Then the first day "Visa" asks for 52,000.00, and the second one for the 100,000.00 that are calculated, until 2027-02-05
- **AC-ACC-043-11 — Back to what was calculated (A2)**
  Given that statement of 52,000.00
  When the user returns to what was calculated, or says that it asks for 50,000.00
  Then the minimum payment is 50,000.00 and what the card costs is what it was
- **AC-ACC-043-12 — Deleting a payment (A4, BR-ACC-045)**
  Given that statement of 52,000.00 and a payment of 52,000.00 or of 30,000.00, or that of 100,410.17 and one of 200.00
  When the user deletes the payment
  Then the card asks again for 52,000.00, or for 100,410.17
- **AC-ACC-043-13 — Interest of what has no installments (A3, BR-ACC-046)**
  Given a card at those rates where only 100,000.00 were bought, in one installment, on 2026-12-14, whose statement asks for 102,000.00
  When the user pays 1,000.00
  Then an expense of 1,000.00 is recorded, the card still owes 100,000.00 and asks for 101,000.00
- **AC-ACC-043-14 — The bank asks for another amount in the end (BR-ACC-046)**
  Given that statement of 52,000.00
  When the user pays 52,500.00, or 50,000.00, and says that the bank asked for them
  Then the expense is of 11,482.59 the first time and of 8,982.59 the second one, and nothing else is asked for until 2027-02-05
- **AC-ACC-043-15 — What cannot be said (A5)**
  Given "Visa", the same card without its days, and the same one with the installment of January paid
  When the user says that the statement of each one asks for 150,000.00, 52,000.00 and 1,000.00
  Then nothing changes, and the user is told that something may not be recorded, that the card has no days and that no statement asks for anything
- **AC-ACC-043-16 — Something changed meanwhile (A6)**
  Given that another device paid the installment of January, or bought something that this one does not know, before the cut
  When this one says that the statement asks for 52,000.00
  Then the server refuses it and nothing changes
- **AC-ACC-043-17 — Without a connection (A7)**
  Given "Visa" on a device without a connection
  When the user says that its statement asks for 52,000.00, pays 30,000.00 and the connection returns
  Then the device had the new figures at once, and the server has the same ones
- **AC-ACC-043-18 — Seeing before saving**
  Given "Visa"
  When the user changes its minimum payment and gives 52,000.00, 8,982.59 and 150,000.00
  Then for each one the system says that it is 2,000.00 more of interest, that only the interest was charged, or that something may not be recorded, and how the next payments change; once 52,000.00 are saved, the card says that they have 2,000.00 more of interest, and offers to return to the 50,000.00 that were calculated

**Edge cases**
- What the user said is a difference: when a purchase of before the cut is recorded late or an installment is paid apart, the card still asks for it over what is calculated then.
- With an installment paid apart, the interest that the bank charged besides is still asked for; less interest than calculated is of nobody.
- Changing the days of the card starts another statement, and what was said of the one before is lost.
- What was bought after the cut does not change what the statement asks for.

**Traceability:** FR-ACC-043 · BR-ACC-047, BR-ACC-046, BR-ACC-034, BR-ACC-038, BR-ACC-044, BR-ACC-045 · DEC-304

### FR-ACC-044 — How the bank charges, seen in what it asks for

**Description:** A card starts with the usual way of charging (FR-ACC-033). When its bank does something else, the amount of the statement shows it, and the user says so with one answer.

**Actor:** user · **Trigger:** paying a credit card, or saying what its statement asks for, with another amount than the minimum payment

**Preconditions**
- The account is an enabled credit card of the user, with a closed statement that still asks for something (BR-ACC-034, BR-ACC-038).

**Main flow**
1. The user gives an amount that shows another way of charging (BR-ACC-048).
2. The system proposes that the bank always charges in that way, and shows how the next payments change.
3. The user confirms.
4. The system saves how the card charges, also for what is pending (BR-ACC-037), and records the payment (FR-ACC-042) or what the statement asks for (FR-ACC-043).

**Alternative and error flows**
- **A1 — Only this time:** how the card charges does not change, and the difference is interest of that payment (BR-ACC-046).
- **A2 — The user pays it for another reason:** what they pay below or above is read as in FR-ACC-042.
- **A3 — The amount shows no other way:** nothing is proposed.
- **A4 — The payment is refused:** how the card charges does not change either.
- **A5 — The payment is deleted:** the card still charges as the user accepted.
- **A6 — Without a connection:** everything is saved on the device and uploaded later, in the same order (BR-XCT-008).

**Postconditions**
- The card charges in that way what is pending and what is recorded from then on, and the system does not propose it again.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | that of FR-ACC-042 or FR-ACC-043 | yes | — | — | BR-ACC-048 |
| the bank always charges in that way | yes/no | only when the amount shows one | — | yes | BR-ACC-048 |

**Acceptance criteria**

The card is that of FR-ACC-042: "Visa", cut on day 15 and paid on day 5, at 2 % a month for purchases and 2.5 % for cash advances, which asks for 50,000.00 of a laptop with 10 installments left and 449,129.25 of principal. "Checking" has 1,000,000.00. Today is 2026-12-20.

- **AC-ACC-044-01 — The installments go down (BR-ACC-048, BR-ACC-037)**
  Given "Visa"
  When the user pays 53,895.52 and accepts that its installments go down
  Then the expense is of 8,982.59 and the transfer of 44,912.93, the next payment is 52,997.26, the last one 45,811.14, and what is bought from then on goes down too
- **AC-ACC-044-02 — Only this time (A1)**
  Given "Visa"
  When the user pays 53,895.52 and says that it is only this time
  Then the expense is of 12,878.11 and the transfer of 41,017.41, the next payment is 50,000.00 and how the card charges does not change
- **AC-ACC-044-03 — The first payment without interest (BR-ACC-048, BR-ACC-013)**
  Given "Visa", where 600,000.00 were bought in 6 installments on 2026-12-10
  When the user pays 145,115.49 and accepts that the first payment of a purchase has no interest
  Then the expense is of 8,982.59 and the transfer of 136,132.90, and the next payments are 169,115.49 and 157,115.49
- **AC-ACC-044-04 — In what the statement asks for (FR-ACC-043)**
  Given "Visa"
  When the user says that its statement asks for 53,895.52 and accepts that its installments go down
  Then the minimum payment is 53,895.52 and the next one 52,997.26, 69,766.41 of interest are expected, and the statement asks for nothing besides what is calculated
- **AC-ACC-044-05 — Almost the same amount (BR-ACC-048, BR-ACC-046)**
  Given "Visa"
  When the user pays 53,900.00 and accepts that its installments go down
  Then the expense is of 8,987.07 and the transfer of 44,912.93, and the next payment is 52,997.26
- **AC-ACC-044-06 — How close it has to be (A3, BR-ACC-048)**
  Given "Visa"
  When the user gives 53,710.01 or 54,100.55
  Then no way of charging is proposed; with 53,710.02 and 54,100.54 it is
- **AC-ACC-044-07 — The same every month again (BR-ACC-048)**
  Given "Visa", whose user had said that its installments go down, also what is pending, and which asks for 53,895.52
  When the user pays 50,000.00 and accepts that they are the same every month
  Then the expense is of 8,982.59 and the transfer of 41,017.41, and the next payment is 50,000.00
- **AC-ACC-044-08 — Several debts (BR-ACC-048)**
  Given "Visa" with a cash advance of 100,000.00 in 36 installments, of 2026-12-14
  When the user pays 59,173.30 and accepts that its installments go down
  Then the expense is of 11,482.59 and the transfer of 47,690.71, and the next payment is 58,205.60
- **AC-ACC-044-09 — Two things at once (A3, BR-ACC-048)**
  Given a card that owes only a purchase of 600,000.00 in 6 installments, none of them paid, and asks for 107,115.49
  When the user gives 100,000.00, which would be installments that go down with the first one free of interest, or a purchase without interest
  Then no way of charging is proposed; with 112,000.00, the installments go down, and with 95,115.49, the first payment has no interest
- **AC-ACC-044-10 — A card that nobody said how it charges (FR-ACC-034)**
  Given a card whose user never said how it charges, with that purchase recorded in installments that go down, which asks for 112,000.00
  When the user pays 107,115.49 and accepts that the installments are the same every month
  Then 5 are left, of 107,115.49 but the last one, 107,115.46, and the system no longer asks how the bank charges
- **AC-ACC-044-11 — After saying another amount (BR-ACC-047)**
  Given "Visa", whose user had said that its statement asks for 52,000.00
  When they pay 53,895.52 and accept that its installments go down
  Then the payment is that of AC-ACC-044-01, and nothing is left of what they had said
- **AC-ACC-044-12 — The payment is deleted (A5)**
  Given the payment of AC-ACC-044-01
  When the user deletes it
  Then "Visa" owes 449,129.25 again and asks for 53,895.52
- **AC-ACC-044-13 — The payment is refused (A4, BR-ACC-004)**
  Given "Visa" and an account with 10,000.00
  When the user pays 53,895.52 from that account and accepts that its installments go down
  Then nothing is recorded, and "Visa" still charges the same every month and asks for 50,000.00
- **AC-ACC-044-14 — Without a connection (A6)**
  Given a device without a connection
  When the user pays as in AC-ACC-044-01, and the connection returns
  Then how the card charges is uploaded before the payment, and the server and the device end with the same installments

**Edge cases**
- The first payment of a purchase that already has one paid does not change, so an amount never shows it.
- Everything that is owed today is an amount of its own, which shows no way of charging.

**Traceability:** FR-ACC-044 · BR-ACC-048, BR-ACC-037, BR-ACC-046, BR-ACC-047, BR-ACC-013, BR-ACC-004 · DEC-306
