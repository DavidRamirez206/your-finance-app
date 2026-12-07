# ADR-0017 — Testing strategy

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The specification has 545 acceptance criteria in Given/When/Then form. Integrity rules are critical
(NFR-DATA-001); animations must be fluid (NFR-UX-001).

## Decision drivers

- NFR-DATA-001, NFR-DATA-002, NFR-UX-001, NFR-REL-001, NFR-OFFL-003, NFR-MAINT-001.

## Options considered

### Option 1 — Layered tests driven by the acceptance criteria

| Level | Where | What |
|---|---|---|
| Rules | `rules` (JVM unit tests) | every AC about calculations and rules; property-based tests for balances, latest-transaction order, amortization, recurrence |
| Backend | `backend` (integration tests against a real PostgreSQL in a container) | command processing, rejections, change feed, scheduled jobs, authorization |
| Contract | backend and Android repositories | command and change-feed payloads, profile photo endpoints |
| App | `app` (local + instrumented tests) | ViewModels, Room, outbox worker, offline scenarios, kill-during-write |
| UI | `app` (Compose UI tests, screenshot tests) | main flows; hide amounts; both languages; theme switches |
| Performance | Macrobenchmark on the reference device | startup, frame timing for the 10 key flows |

- Each test names the AC it covers (`AC-TRX-025-03`), so coverage of the specification can be listed.
- Reference device for performance: a mid-range phone with 4 GB of RAM, chosen when the first build exists.

- **Pros:** traceable from requirement to test; most rules tested once in `rules`.

### Option 2 — Mostly end-to-end UI tests

- **Cons:** slow, brittle, poor for rules with many cases.

## Decision

Accepted on 2026-12-07: Option 1.

## Consequences

- **Positive:** a report of ACs covered by tests.
- **Negative / trade-offs:** discipline to tag tests with AC ids.

## Implementation notes

- Unit tests of the app's data layer run on the JVM with Robolectric, against a real Room database in
  memory; the server is a scripted fake or a local mock web server, never the network.
- Backend integration tests replace the exchange-rate provider with a fake that answers from rates the
  test gives it.
