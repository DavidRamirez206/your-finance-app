# CUR — Currencies & exchange rates

> Requirements catalog for the currencies and exchange rates domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The local currency, the currencies available to the user, exchange rates and every conversion between
currencies. Number formatting is in SET and XCT.

## Functional requirements

### FR-CUR-001 — Local currency

- **Statement:** The user chooses a local currency at registration and can change it in settings; totals and statistics are shown in it.
- **Source:** SRC L88; DEC-008
- **Status:** confirmed
- **Depends on:** FR-AUT-001

### FR-CUR-002 — Available currencies

- **Statement:** The user can pick a currency from the currencies available to them, which start with the local currency and USD, and add further currencies from the list offered by the exchange-rate provider, also from the field where a currency is picked.
- **Source:** SRC L34; DEC-048, DEC-227
- **Status:** confirmed
- **Screen notes:** UI-CUR-001, UI-CUR-002
- **Notes:** For Colombian users this is the source's default set, COP and USD.

### FR-CUR-003 — Currency data on addition

- **Statement:** When a currency is added, the system shall load its code, its symbol, its exchange rate to the local currency and the inverse rate.
- **Source:** SRC L34
- **Status:** confirmed
- **Rules:** BR-CUR-003

### FR-CUR-004 — Exchange rates from a provider

- **Statement:** The system shall obtain exchange rates from an external provider and refresh them periodically, keeping the latest rates on the device for offline use.
- **Source:** SRC L34; DEC-005, DEC-014
- **Status:** confirmed
- **Rules:** BR-CUR-005
- **Notes:** Provider and refresh frequency are chosen in the technical phase.

### FR-CUR-005 — Transfers between accounts in different currencies

- **Statement:** For a transfer between accounts in different currencies, the system shall compute the destination amount with the exchange rate stored for the day and show it with that rate before confirming; the effective rate is stored with the transfer.
- **Source:** SRC L109; DEC-005, DEC-179, DEC-227
- **Status:** confirmed
- **Rules:** BR-CUR-001, BR-CUR-002
- **Depends on:** FR-TRX-003
- **Notes:** DEC-005 let the user adjust the destination amount; DEC-179 replaced that.

### FR-CUR-006 — Conversion to local currency

- **Statement:** The system shall convert amounts in other currencies to the local currency for totals and statistics, and shall show beside each balance or transaction in another currency what it is worth in the local one.
- **Source:** SRC L88, L199; DEC-006, DEC-227, DEC-321
- **Status:** confirmed
- **Rules:** BR-CUR-002, BR-CUR-006, BR-CUR-008
- **Notes:** Flows use the transaction date's rate (DEC-006); balances use the rate of the day shown (DEC-047).

### FR-CUR-007 — Change the local currency

- **Statement:** The user can change the local currency to another of their currencies; every total and statistic is then shown in the new currency with the rate of each transaction's date, and no amount of an account or a transaction changes.
- **Source:** SRC L88; DEC-179, DEC-227
- **Status:** confirmed
- **Rules:** BR-CUR-002, BR-CUR-005
- **Screen notes:** UI-CUR-002

## Business rules

### BR-CUR-001 — Two decimal places for every currency

- **Rule:** Every amount in every currency has exactly two decimal places.
- **On violation:** Input with more decimals is rejected.
- **Source:** DEC-007
- **Status:** confirmed
- **Applies to:** FR-CUR-005, FR-XCT-001

### BR-CUR-002 — Rates used are kept per transaction

- **Rule:** For every transaction whose currency differs from the local currency, the system keeps the exchange rate of the transaction's date (or, for cross-currency transfers, the effective rate), so that historical conversions never change. An amount typed in the local currency (BR-TRX-027) keeps the rate that gives back exactly what was typed. When the local currency changes, each transaction takes the rate of its own date to the new one.
- **On violation:** —
- **Source:** DEC-005, DEC-006, DEC-227
- **Status:** confirmed
- **Applies to:** FR-CUR-005, FR-CUR-006, FR-CUR-007

### BR-CUR-003 — Currency symbol

- **Rule:** A currency is identified by its ISO 4217 code. If it has no symbol, its code is used as symbol.
- **On violation:** —
- **Source:** SRC L34
- **Status:** confirmed
- **Applies to:** FR-CUR-003

### BR-CUR-004 — Currencies in use stay available

- **Rule:** A currency cannot be removed from the user's currencies while the local currency, an account, a planned payment, a budget, a goal, a debt or a shopping list uses it.
- **On violation:** Removal is refused, naming what uses it.
- **Source:** DEC-020
- **Status:** assumed
- **Assumption:** Extends the "in use cannot be deleted" decision to currencies.
- **Applies to:** FR-CUR-002

### BR-CUR-005 — Rates while offline

- **Rule:** Offline, conversions use the latest rates stored on the device. When the transaction is uploaded, the rate of the transaction's date from the provider replaces the provisional one, except for the effective rate of a cross-currency transfer and for an amount typed in the local currency, which are final. A transaction dated before every rate stored on the device uses the earliest of them until its own arrives, so that nothing is left out of a total; a balance as it stood on such a day is left out (BR-CUR-006, DEC-165).
- **On violation:** —
- **Source:** DEC-006, DEC-014, DEC-227
- **Status:** assumed
- **Assumption:** Team proposal for how DEC-006 works without connectivity.
- **Applies to:** FR-CUR-004, FR-XCT-005

### BR-CUR-006 — Converting balances

- **Rule:** Balances and other stocks (overall balance, balance by account or currency, net worth, goal progress) are converted with the rate of the day the value refers to: the latest rate for current values, and each day's rate for historical points. Flows keep BR-CUR-002.
- **On violation:** —
- **Source:** SRC L130, L197-199; DEC-047
- **Status:** confirmed
- **Applies to:** FR-CUR-006, FR-ACC-013, FR-STA-004, FR-STA-005, FR-STA-006, FR-STA-021, BR-GOL-003

### BR-CUR-007 — How a rate is written

- **Rule:** The rate between two currencies is shown as what one unit of the currency worth more is worth in the other, with two decimals from 100 on and up to four below, whatever the direction of the conversion.
- **On violation:** —
- **Source:** DEC-227
- **Status:** confirmed
- **Applies to:** FR-CUR-002, FR-CUR-003, FR-CUR-005, FR-CUR-006

### BR-CUR-008 — What has no rate yet

- **Rule:** An amount in a currency without any stored rate is left out of a figure in another currency. Where a balance made of several accounts is shown in one currency, the user is told which currencies are missing from it.
- **On violation:** —
- **Source:** DEC-201, DEC-321
- **Status:** confirmed
- **Applies to:** FR-CUR-006, FR-ACC-013, FR-GOL-003, FR-STA-004, FR-STA-005, FR-STA-021

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-005 | Exchange rates come from a reliable, preferably free, provider; refresh policy to be set. | availability |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-TRX-003 | Transactions | Transfers between currencies. |
| BR-STA-003 | Statistics | Conversion rules in statistics. |
| FR-XCT-005 | Cross-cutting | Offline operation. |
