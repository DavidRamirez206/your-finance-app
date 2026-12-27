# ADR-0005 — Exchange-rate provider

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Conversions need current rates and the rate of each transaction's date (DEC-005, DEC-006, DEC-047),
including COP. The product owner asked whether Google offers rates for free.

## Decision drivers

- FR-CUR-003 to FR-CUR-007; BR-CUR-002, BR-CUR-005, BR-CUR-006.
- Free or low cost; historical rates; COP coverage; reliability.

## Options considered

### Option 1 — Google

Google has no developer API for exchange rates: its Finance API was shut down in 2012, and the rates in
Google Search and the GOOGLEFINANCE spreadsheet function are not an API. Rejected.

### Option 2 — Frankfurter

Free, open-source API with no key; covers COP (including the official representative rate of Banco de la
República) and many other central banks; historical rates; can be self-hosted with Docker.

- **Pros:** free, no account, official sources, historical series, self-hostable fallback.
- **Cons:** daily rates (enough for this product); community-run public instance.

### Option 3 — Commercial API with free tier (for example ExchangeRate-API)

- **Pros:** 160+ currencies, support.
- **Cons:** API key and quotas; historical data usually in paid plans.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 2, used only by the backend:

- A daily job fetches the rates of every currency in use, against USD, and stores them in a `exchange_rate` table (date, currency, rate); cross rates are derived.
- Apps never call the provider; they get rates from the backend and cache the latest on the device (BR-CUR-005).
- If the public instance fails for more than a day, the backend switches to a self-hosted Frankfurter container.
- For weekends and holidays, the latest earlier rate applies (FR-CUR-004 edge case).

## Consequences

- **Positive:** no cost, official rates, one place to change provider.
- **Negative / trade-offs:** rates are daily, not real-time.
- **Follow-up work:** attribution of sources in the about information, as the provider requests.

## Implementation notes

- The backend uses version 2 of the Frankfurter API (`YFA_RATES_URL`, default
  `https://api.frankfurter.dev/v2`); version 1 is deprecated. Rates are read from
  `/rates?base=USD&quotes=<currencies>`, with `date=YYYY-MM-DD` for the rates in force on a past day.
- COP is available since 1998-07-07 (`/currency/cop`). For COP the backend asks for the provider
  `BANREP` (`providers=BANREP`), the official representative market rate of Banco de la República; every
  other currency uses Frankfurter's default blend of providers.
- `exchange_rate.source` records where each rate came from: `frankfurter:BANREP` or `frankfurter`.
- A rate is stored under the day its provider published it. A date without a BANREP rate (weekend or
  holiday) uses the rate of the latest earlier day: the provider answers that way, and when it answers
  nothing the backend asks for the previous days, up to 7.
- Only the backend calls the provider. The device downloads the offered currencies, the user's ones and
  their stored rates with `GET /v1/currencies` after every download of changes, asking again from the
  latest day it holds, and converts with them while offline (BR-CUR-005). Every amount typed in another
  currency (transactions, transfers, debts, confirmations of planned payments and installments) is
  converted with the stored rate in force on the day, shown with that rate and its day (DEC-227). While a
  currency of the user has no rate on the device, everything is asked again, so its past days arrive too.
- A transaction's `local_rate` is stored when the command arrives only if rates of its date or later are
  already stored; otherwise the daily job fills it in, so the rate of an earlier day is never kept as final.
- `AddCurrency` obtains the rates of the last 400 days, the time a device keeps, in one question
  (`/rates?base=USD&quotes=<currency>&from=YYYY-MM-DD&to=YYYY-MM-DD`) before adding the currency; without a
  rate from the last 7 days the currency is not added (FR-CUR-003 A1).
- A request to the provider gives up after 5 seconds without a connection or 10 without an answer, so a slow
  provider never holds a user's command.

## References

- https://frankfurter.dev
- https://api.frankfurter.dev/v2/openapi.json
- https://api.frankfurter.dev/v2/currency/cop
- https://groups.google.com/g/google-finance-apis/c/q-DbjbzQDGQ
