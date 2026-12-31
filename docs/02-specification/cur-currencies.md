# CUR — Currencies & exchange rates: specification

> Detailed specification of the currencies and exchange rates domain.
> Requirements: `../01-elicitation/domains/cur-currencies.md`.

## 1. Overview

This domain keeps the user's local currency, the currencies available to them, the exchange rates
obtained from an external provider, and every conversion: cross-currency transfers, flows in statistics
(rate of the transaction's date) and balances (rate of the day shown). Every currency uses two decimals.
An account has one currency; an amount can be typed in any of the user's, and the system computes what the
account records (BR-TRX-027). Nobody types a rate nor a converted amount.

Depends on: AUT (local currency chosen at registration), XCT (offline operation). Used by: ACC, TRX,
DBT, PLN, BUD, GOL, STA, SHP.

## 2. Entities

### User currency

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| owner | User | reference | yes | — | — | system |
| code | ISO 4217 code | currency code | yes | unique per user | — | user |
| symbol | Display symbol | text | yes | the code when the currency has no symbol (BR-CUR-003) | — | system |
| isLocal | Local currency of the user | boolean | yes | exactly one per user | false | user |
| addedAt | When it was added | datetime | yes | UTC | — | system |

### Exchange rate

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| from / to | Currency pair | currency codes | yes | — | — | system |
| date | Day the rate applies to | date | yes | — | — | provider |
| rate | Units of `to` per unit of `from` | decimal | yes | > 0, at least 6 significant digits | — | provider |
| inverseRate | 1 ÷ rate | decimal | yes | — | — | system |
| fetchedAt | When it was obtained | datetime | yes | UTC | — | system |

Transactions keep their own rate (BR-CUR-002; attributes `localRate`, `effectiveRate` in TRX).

## 3. States

### Rate held by a transaction recorded offline

```mermaid
stateDiagram-v2
    [*] --> Provisional: recorded offline with the latest stored rate
    Provisional --> Final: uploaded; provider rate of the transaction date stored
    [*] --> Final: recorded online
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| — | Provisional | offline recording of a transaction in a non-local currency | — | statistics use the stored rate meanwhile |
| Provisional | Final | upload accepted | not the effective rate of a transfer, nor the rate of an amount typed in the local currency | provider rate of that date replaces it (BR-CUR-005) |

## 4. Domain invariants

- BR-CUR-001 — Every amount has exactly two decimals, in every currency.
- BR-CUR-002 — Rates used by transactions never change after they are final.
- BR-CUR-004 — A currency in use cannot be removed from the user's currencies.
- Exactly one local currency per user, and it is one of their currencies.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| RatesRefreshed | new rates obtained from the provider | ACC (overall balance), STA, GOL |
| LocalCurrencyChanged | the user changes the local currency | STA, HOM, ACC, BUD views |

## 6. Permissions

Currencies and rates of a user are visible only to that user. Rates themselves are shared reference data.

## 7. Functional requirements

### FR-CUR-001 — Local currency

**Description:** The local currency is chosen at registration and can be changed in settings.

**Actor:** user · **Trigger:** registration; changing it in settings

**Preconditions**
- None.

**Main flow**
1. At registration the user picks a currency from the provider's list (FR-AUT-001).
2. The system stores it as local currency and adds it to the user's currencies.

**Alternative and error flows**
- **A1 — Change later**: see FR-CUR-007.

**Postconditions**
- Totals and statistics are shown in it.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| localCurrency | currency code | yes | currencies offered by the provider | none | — |

**Acceptance criteria**

- **AC-CUR-001-01 — Local currency at registration**
  Given a person registering with country Colombia and local currency COP
  When registration completes
  Then COP is their local currency and totals are shown in COP
- **AC-CUR-001-02 — Required**
  Given a person registering
  When they leave the local currency empty
  Then registration is rejected

**Edge cases**
- The local currency counts as "in use" (BR-CUR-004).

**Traceability:** FR-CUR-001 · DEC-008 · SRC L88

### FR-CUR-002 — Available currencies

**Description:** The user's currencies start with the local currency and USD; more can be added, also where a currency is picked.

**Actor:** user · **Trigger:** registration; adding a currency

**Preconditions**
- None.

**Main flow**
1. At registration the system adds the local currency and USD (one entry if the local currency is USD).
2. The user can add any other currency offered by the provider (FR-CUR-003), from the list of their currencies or from any amount whose currency is picked; what was already typed stays.
3. The user can remove a currency that is not in use (BR-CUR-004).

**Alternative and error flows**
- **A1 — Currency in use** (BR-CUR-004): removal refused, naming what uses it.
- **A2 — Already added**: the currency is not added twice.

**Postconditions**
- Currency fields offer exactly the user's currencies.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| code | currency code | yes | offered by the provider, not already added | — | BR-CUR-004 |

**Acceptance criteria**

- **AC-CUR-002-01 — Defaults for a Colombian user**
  Given a user registered with local currency COP
  When they open a currency field
  Then COP and USD are offered
- **AC-CUR-002-02 — Defaults for another country**
  Given a user registered with local currency EUR
  When they open a currency field
  Then EUR and USD are offered, and COP is not
- **AC-CUR-002-03 — Currency in use cannot be removed (BR-CUR-004)**
  Given a USD account
  When the user tries to remove USD from their currencies
  Then removal is refused, naming the account
- **AC-CUR-002-04 — Unused currency removed (BR-CUR-004)**
  Given EUR added and used by nothing
  When the user removes EUR
  Then EUR is no longer offered
- **AC-CUR-002-05 — Currency added where it is picked**
  Given an expense with the amount 25.00 typed and EUR not among the user's currencies
  When the user picks EUR as the currency of that amount and confirms adding it
  Then EUR is among their currencies and the amount is 25.00 EUR

**Edge cases**
- Adding a currency requires connectivity to load its data (FR-CUR-003); offline, only stored currencies are offered.

**Traceability:** FR-CUR-002 · BR-CUR-004, BR-CUR-007 · DEC-048, DEC-227 · SRC L34

### FR-CUR-003 — Currency data on addition

**Description:** Adding a currency loads its code, symbol, rate and inverse rate.

**Actor:** system · **Trigger:** the user adds a currency

**Preconditions**
- Connectivity (BR-XCT-009).

**Main flow**
1. The system obtains the currency's code, symbol and its rate to the local currency from the provider.
2. It stores the symbol, or the code when there is no symbol (BR-CUR-003), and computes the inverse rate.

**Alternative and error flows**
- **A1 — Provider unavailable**: the currency is not added; the user is asked to retry later.

**Postconditions**
- The currency can be used in accounts and other records.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| code | currency code | yes | ISO 4217 | — | BR-CUR-003 |

**Acceptance criteria**

- **AC-CUR-003-01 — Data loaded (BR-CUR-003)**
  Given local currency COP and a provider rate of 1 EUR = 4,400.00 COP
  When the user adds EUR
  Then EUR is stored with symbol "€", rate 4,400.00 and inverse rate 0.000227 (rounded to six decimals)
- **AC-CUR-003-02 — No symbol uses the code (BR-CUR-003)**
  Given a currency without symbol in the provider's data, such as CHF
  When the user adds it
  Then its symbol is "CHF"

**Edge cases**
- Adding the local currency again is ignored.

**Traceability:** FR-CUR-003 · BR-CUR-003 · SRC L34

### FR-CUR-004 — Exchange rates from a provider

**Description:** Rates are refreshed from the provider and kept on the device for offline use.

**Actor:** system · **Trigger:** periodic refresh; reconnection

**Preconditions**
- None.

**Main flow**
1. While online, the system refreshes the rates of the user's currencies (frequency chosen in phase 4).
2. It stores the latest rates on the device.
3. Offline, conversions use the stored rates (BR-CUR-005).

**Alternative and error flows**
- **A1 — Provider unavailable**: stored rates keep being used and their date is shown where rates matter.

**Postconditions**
- Each user currency has a latest rate and the rates of past dates needed by its transactions.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-CUR-005 |

**Acceptance criteria**

- **AC-CUR-004-01 — Offline uses stored rate (BR-CUR-005)**
  Given the last stored rate 1 USD = 4,000.00 COP and the device offline
  When the user records an expense of 10.00 USD
  Then statistics count it as 40,000.00 COP until it is uploaded
- **AC-CUR-004-02 — Provisional rate replaced on upload (BR-CUR-005)**
  Given the expense of AC-CUR-004-01 recorded on 2026-03-10 and a provider rate for 2026-03-10 of 4,050.00
  When it is uploaded
  Then statistics count it as 40,500.00 COP

**Edge cases**
- Provider without rate for a date (weekend, holiday) → the latest earlier rate is used.

**Assumptions**
- Offline handling of rates (BR-CUR-005) is a team proposal.

**Traceability:** FR-CUR-004 · BR-CUR-005 · DEC-005, DEC-014 · SRC L34

### FR-CUR-005 — Transfers between accounts in different currencies

**Description:** The destination amount is computed with the rate stored for the day and shown before confirming; the effective rate is kept.

**Actor:** user / system · **Trigger:** a transfer between accounts of different currencies (FR-TRX-003)

**Preconditions**
- Both currencies have a stored rate.

**Main flow**
1. The system computes destinationAmount = amount × rate, rounded to two decimals (BR-CUR-001), and shows it with the rate and its date (BR-CUR-007).
2. The user confirms.
3. The system stores the effective rate with the transfer (BR-CUR-002).

**Alternative and error flows**
- **A1 — Destination amount out of bounds** (BR-TRX-001), or below 0.01: rejected.
- **A2 — No stored rate between the two currencies**: rejected, telling the user which data is missing (BR-TRX-027).

**Postconditions**
- The effective rate is final and never replaced (BR-CUR-005).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| destinationAmount | money | computed | 0.01–999,999,999.99, two decimals | amount × rate | BR-CUR-001 |

**Acceptance criteria**

- **AC-CUR-005-01 — Computed amount (BR-CUR-001)**
  Given a rate of the day of 1 USD = 3,987.456 COP
  When the user transfers 10.00 USD to a COP account
  Then the destination amount is 39,874.56
- **AC-CUR-005-02 — Effective rate kept (BR-CUR-002)**
  Given the transfer of AC-CUR-005-01
  When the provider rate later changes
  Then the transfer keeps effective rate 3,987.456 and 39,874.56 credited
- **AC-CUR-005-03 — How the rate is written (BR-CUR-007)**
  Given 1 USD = 4,100.00 COP
  When the user moves COP to a USD account, or USD to a COP account
  Then in both cases the rate reads "1 USD = 4,100.00 COP"

**Edge cases**
- Two foreign currencies (USD to EUR): the rate is derived through the provider's cross rate.
- Below 100 a rate shows up to four decimals: "1 USD = 0.8512 EUR" is written "1 EUR = 1.1748 USD".

**Traceability:** FR-CUR-005 · BR-CUR-001, BR-CUR-002, BR-CUR-007 · DEC-005, DEC-179, DEC-227 · SRC L109

### FR-CUR-006 — Conversion to local currency

**Description:** Flows convert at their date's rate; balances at the rate of the day they refer to. What is in another currency also says what it is worth in the local one.

**Actor:** system · **Trigger:** any total or statistic in local currency; showing a balance or a transaction in another currency

**Preconditions**
- None.

**Main flow**
1. For income, expenses and other flows, the system uses the rate stored with each transaction (BR-CUR-002).
2. For balances, it uses the latest rate for current values and each day's rate for historical points (BR-CUR-006).
3. Beside each balance and each transaction in another currency it shows the value in the local currency, computed the same way.

**Alternative and error flows**
- **A1 — No stored rate** (BR-CUR-008): the amount shows in its own currency only, and a figure that leaves it out says so.

**Postconditions**
- Historical flows never change with later rates.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-CUR-002, BR-CUR-006 |

**Acceptance criteria**

- **AC-CUR-006-01 — Flow at its date's rate (BR-CUR-002)**
  Given an expense of 100.00 USD on 2026-01-10 when 1 USD = 4,000.00 COP, and today 1 USD = 4,500.00
  When January expenses are shown in COP
  Then that expense counts as 400,000.00
- **AC-CUR-006-02 — Balance at today's rate (BR-CUR-006)**
  Given a USD account with 100.00 and today 1 USD = 4,500.00 COP
  When the balance by currency is shown
  Then USD shows 450,000.00 COP
- **AC-CUR-006-03 — Historical balance at that day's rate (BR-CUR-006)**
  Given that account held 100.00 USD on 2026-01-31 when 1 USD = 4,100.00
  When the balance trend shows 2026-01-31
  Then the USD account contributes 410,000.00 COP to that point
- **AC-CUR-006-04 — Local value beside the amount (BR-CUR-002, BR-CUR-006)**
  Given local currency COP, a USD account with 100.00 and today 1 USD = 4,100.00 COP
  When the user looks at the account
  Then 100.00 USD shows with its value of 410,000.00 COP
- **AC-CUR-006-05 — What has no rate yet (BR-CUR-008)**
  Given accounts with 500,000.00 COP and 100.00 EUR, a currency without any stored rate
  When the net worth or the available money is shown
  Then it is 500,000.00 COP and the user is told that what is in EUR is missing

**Edge cases**
- Transactions in the local currency need no rate.
- A transaction another member recorded in a joint account keeps a rate to that member's local currency; for the user it is worth what the rate of its date says.

**Traceability:** FR-CUR-006 · BR-CUR-002, BR-CUR-006, BR-CUR-007, BR-CUR-008 · DEC-006, DEC-047, DEC-227, DEC-321 · SRC L88, L199

### FR-CUR-007 — Change the local currency

**Description:** Changing the local currency re-expresses totals; no record changes.

**Actor:** user · **Trigger:** changing the local currency in settings

**Preconditions**
- Connectivity, to obtain rates to the new currency.

**Main flow**
1. The user picks another of their currencies as the local one and confirms (BR-XCT-010).
2. The system obtains the rates needed (historical ones for stored transaction dates), gives each transaction the rate of its own date to the new currency (BR-CUR-002) and shows every total and statistic in it.

**Alternative and error flows**
- **A1 — Rates unavailable**: the change is not applied and the user is told.
- **A2 — A currency that is not the user's yet**: it is added first (FR-CUR-002).
- **A3 — No connectivity**: the change is not applied and the user is told.

**Postconditions**
- Accounts and transactions are unchanged; the old local currency stays among the user's currencies.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| localCurrency | currency code | yes | one of the user's currencies | current | BR-CUR-002 |

**Acceptance criteria**

- **AC-CUR-007-01 — Records untouched (BR-CUR-002)**
  Given local currency COP and an expense of 40,000.00 COP
  When the user changes the local currency to USD
  Then the expense is still 40,000.00 COP, and totals are shown in USD
- **AC-CUR-007-02 — Historical flows converted with their date's rate (BR-CUR-002)**
  Given that expense recorded on 2026-01-10 when 1 USD = 4,000.00 COP
  When January expenses are shown after the change
  Then it counts as 10.00 USD
- **AC-CUR-007-03 — The old local currency stays (BR-CUR-004)**
  Given local currency COP and the currencies COP and USD
  When the user changes the local currency to USD and confirms
  Then USD is the local currency and COP is still among their currencies
- **AC-CUR-007-04 — No rates of the new currency (BR-CUR-005)**
  Given EUR among the user's currencies without any rate that can be obtained
  When the user changes the local currency to EUR
  Then the change is not applied, COP is still the local currency and the user is told why

**Edge cases**
- Budgets and goals keep their own currencies.
- An amount typed in the new local currency counts exactly as typed (BR-CUR-002).

**Traceability:** FR-CUR-007 · BR-CUR-002, BR-CUR-005 · DEC-179, DEC-227 · SRC L88
