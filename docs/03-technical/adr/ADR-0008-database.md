# ADR-0008 — Databases

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The server needs strict transactions, row locks per account, exact numbers and reporting queries. The
device needs a local relational store for offline use (ADR-0002).

## Decision drivers

- NFR-DATA-001 to NFR-DATA-003, NFR-PERF-002, NFR-PERF-005, NFR-OFFL-003.

## Options considered

### Option 1 — PostgreSQL on the server, SQLite (Room) on the device

- **Pros:** ACID transactions, `SELECT … FOR UPDATE` per account, `NUMERIC`, partial indexes, mature backups; Room is the standard Android relational store.
- **Cons:** none relevant.

### Option 2 — MySQL on the server

- **Pros:** widely hosted.
- **Cons:** no advantage here over PostgreSQL.

### Option 3 — Document database

- **Cons:** weaker multi-row transactions for this use; rejected.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1. Server schema migrations with a versioned migration tool; device schema versioned with Room
migrations. Full-text-like search on the device with SQLite indexes on normalized (lowercase, accent-free)
copies of searchable fields (BR-XCT-012).

## Consequences

- **Positive:** the integrity rules can be enforced with database constraints and locks.
- **Negative / trade-offs:** two schemas to keep aligned; the shared rules module and contract tests reduce drift.
- **Follow-up work:** physical model in `data-model.md` once accepted.
