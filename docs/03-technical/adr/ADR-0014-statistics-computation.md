# ADR-0014 — Statistics computation

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Statistics and gauges must work offline (NFR-OFFL-001) and respond within 1 s for 5 years of data
(NFR-PERF-005). Formulas live in the shared rules module (ADR-0007).

## Decision drivers

- NFR-OFFL-001, NFR-PERF-005, NFR-MAINT-001.

## Options considered

### Option 1 — Compute on the device from the local database

- SQL aggregates on the device (sums by day, category, tag, nature) feed the formulas in `rules`.
- A local daily-summary table (per account, per day: income, expense, transfers in/out, closing balance) is maintained incrementally on every change and rebuilt for affected days after reclassifications or deletions; long periods read summaries instead of raw transactions.
- The server computes only what it needs for notifications (budgets, gauges are not notified).

- **Pros:** works offline; no server cost; fast with summaries.
- **Cons:** summaries must stay consistent (rebuild logic).

### Option 2 — Compute on the server

- **Cons:** not available offline; server cost; contradicts NFR-OFFL-001.

## Decision

Accepted on 2026-12-07: Option 1.

## Consequences

- **Positive:** statistics offline and instant.
- **Negative / trade-offs:** budget alerts on the server and progress on the device use the same `rules` code to avoid differences.
