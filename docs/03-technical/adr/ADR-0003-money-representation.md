# ADR-0003 — Money representation

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Every currency uses two decimals (DEC-007). A single amount is at most 999,999,999.99, but totals,
statistics and installment schedules exceed it. Interest and conversions produce intermediate values
with many decimals; results are rounded half away from zero only when stored or shown (BR-XCT-003).

## Decision drivers

- NFR-DATA-002 — no binary floating point for money.
- BR-ACC-012 to BR-ACC-014 — interest calculations to the cent.
- CON-004.

## Options considered

### Option 1 — Integer minor units

Amounts stored as a 64-bit integer number of cents (999,999,999.99 → 99,999,999,999). Calculations that
need fractions (interest, conversion, averages) use arbitrary-precision decimals and round back to cents.

- **Pros:** exact, compact, fast; impossible to store a third decimal; simple to compare and sum.
- **Cons:** conversion at the edges (display, input).

### Option 2 — Decimal types everywhere

`BigDecimal` in code, `NUMERIC(19,2)` in the database.

- **Pros:** readable values.
- **Cons:** scale must be enforced everywhere; slower; easy to leak extra decimals.

### Option 3 — Floating point

- **Cons:** inexact; rejected by NFR-DATA-002.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1, with these details:

- `Money(amountMinor: Long, currency: String)` value type in the shared rules module (ADR-0007).
- Database: `BIGINT` for amounts; exchange rates as `NUMERIC(24,12)`; interest rates as `NUMERIC(9,6)`.
- Intermediate calculations with `BigDecimal`, rounding mode HALF_UP (half away from zero) at the end.
- Display and input go through one formatter that applies the user's number format (BR-XCT-002).

## Consequences

- **Positive:** exactness by construction.
- **Negative / trade-offs:** every API field is documented as minor units.
- **Follow-up work:** formatter and parser tests with both number formats.
