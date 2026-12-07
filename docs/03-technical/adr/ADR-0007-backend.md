# ADR-0007 — Backend architecture and language

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

A backend is required for sync, server time, re-validation of every change, scheduled jobs (rates,
reminders, overdue debts, budget alerts, warranty reminders), sharing between users and data deletion.
The same rules run offline on the device and on the server (NFR-MAINT-001).

## Decision drivers

- CON-010, BR-XCT-008, NFR-DATA-001, NFR-MAINT-001.
- Strict transactions; scheduled jobs; security.
- Cost and team experience.

## Options considered

### Option 1 — Kotlin + Spring Boot, modular monolith

- **Pros:** mature transactions, security, scheduling and testing; large ecosystem; Kotlin shared with the app.
- **Cons:** heavier runtime and slower startup than lighter frameworks (irrelevant for an always-on service).

### Option 2 — Kotlin + Ktor

- **Pros:** lightweight, coroutine-native, same language.
- **Cons:** fewer built-in pieces (security, scheduling, transactions are assembled by hand).

### Option 3 — Backend-as-a-service (Supabase: Postgres, auth, storage)

- **Pros:** little backend code; free tier (500 MB database, 50,000 monthly active users) to start.
- **Cons:** the ordered, validated command processing would live in SQL functions or edge functions in another language, so rules could not be shared with the app; free projects pause when inactive.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1: a Kotlin + Spring Boot modular monolith (one deployable, modules per domain), PostgreSQL
(ADR-0008), plus a **shared pure-Kotlin rules module** used by both the app and the backend, containing:
amount expressions (BR-XCT-001), money and rounding (ADR-0003), period calculation (BR-TRX-020,
BR-SET-004), recurrence (BR-PLN-004/005), amortization (BR-ACC-012 to BR-ACC-014), balance bounds and
the latest-transaction check (BR-ACC-004, BR-TRX-009/010), and statistic formulas (BR-STA-*).

## Consequences

- **Positive:** one implementation of every rule; the specification's acceptance criteria run once against the shared module.
- **Negative / trade-offs:** the shared module must stay free of Android and Spring dependencies.
- **Follow-up work:** module layout in ADR-0016.

## References

- https://supabase.com/pricing
