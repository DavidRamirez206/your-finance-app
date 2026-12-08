# ADR-0002 — Offline-first synchronization

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The app must work without connectivity and upload changes later (DEC-014). The rules are strict: pending
changes go up in creation order, a failed one blocks the rest, the server re-validates every change
against its own data (latest-transaction rule, balance bounds), and several devices may be used at once
(DEC-045). Downloads must bring changes made on other devices and by shared lists.

## Decision drivers

- FR-XCT-005, FR-XCT-006, FR-XCT-007; BR-XCT-005 to BR-XCT-008.
- NFR-OFFL-001 to NFR-OFFL-003, NFR-DATA-001.
- Mostly single-user data; small shared areas (shopping lists, later groups).

## Options considered

### Option 1 — Own outbox and change feed

The device database is the source of truth for the UI. Every confirmed change is written, in the same
local transaction, to an ordered outbox table. A background worker uploads the outbox head to a
command endpoint (`POST /commands`, one command per change, idempotent by id); the server validates it in
one database transaction and answers accepted or rejected with a reason. Downloads use a change feed
(`GET /changes?since=<cursor>`) per user.

- **Pros:** exactly the semantics required (strict order, blocking, typed rejections); no extra service; full control.
- **Cons:** the change feed and conflict cases must be built and tested by the team.
- **Cost / effort:** medium.
- **Risks:** subtle bugs in the change feed; mitigated by property tests (NFR-DATA-001).

### Option 2 — PowerSync sync engine

PowerSync keeps an on-device SQLite database in sync with a backend Postgres database. Writes are applied
locally and queued for upload to the team's own backend API, which can apply the business rules. The
service can be self-hosted (Open Edition, source-available under the Functional Source License) or used
as a cloud plan; client SDKs are Apache-2.0 and there is a Room integration in beta.

- **Pros:** download sync, partial replication and real-time streams come ready.
- **Cons:** one more service to run (logical replication on Postgres); its upload model must be adapted to "first failure blocks the rest" and to typed rejections; Room support is beta.
- **Cost / effort:** lower for downloads, higher operational surface.
- **Risks:** dependency on a young vendor and license terms.

### Option 3 — Document database with built-in offline cache

Writes merge on the server with last-write-wins.

- **Pros:** almost no sync code.
- **Cons:** cannot enforce ordered, validated, blocking uploads; breaks the latest-transaction rule. Rejected.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1. The upload rules are the heart of the product's integrity and are easier to guarantee in a
small, explicit outbox than to bend a general sync engine to them. The change feed is simple because
each user mostly syncs their own data. Option 2 remains the fallback if download sync proves costly.

Details of Option 1:

- **Local:** Room (SQLite) with the same entities as the server plus `syncState`; the outbox stores the
  command payload, its position and attempts.
- **Upload:** WorkManager unique chain, runs on connectivity; head-of-line blocking; retries 5 times with
  backoff (BR-XCT-006); business rejections stop at once and notify (FR-XCT-007).
- **Server:** one database transaction per command; per-account row lock to evaluate the
  latest-transaction rule and bounds; `receivedAt` stamped; idempotency key = command id.
- **Download:** every server row has a monotonically increasing `version`; the device asks for changes
  after its last cursor; applied changes never overwrite local pending ones.

## Consequences

- **Positive:** the specification's offline behavior maps one-to-one onto the design.
- **Negative / trade-offs:** the team owns the sync code.
- **Follow-up work:** command catalog in the architecture document; property tests of upload sequences.

## Implementation notes

- **Order of versions.** A version is taken when a row is written and becomes visible when its
  transaction commits, so a transaction that commits late could leave a row behind a cursor that
  already moved past it. To prevent that, writers are serialized with transaction-scoped advisory
  locks: every transaction of a user takes the lock of that user, and a transaction that writes rows
  of a shopping list or a group also takes the lock of that list or group. The order is fixed, so
  transactions cannot wait for each other: the user first, then the lists and groups in ascending
  order of id. The change feed takes the lock of the user and of every list and group the user takes
  part in before it reads, so what it returns is complete up to its cursor. The job that fills
  exchange rates takes the lock of the user whose transaction it updates.
- **Future improvement.** Instead of serializing, serve only rows whose transactions are known to be
  committed: record the transaction id with each version and return rows below
  `pg_snapshot_xmin(pg_current_snapshot())`. Writers of one list or group would then no longer wait
  for each other.
- **Discarding a rejected change.** When the user discards a change the server rejected, the device
  removes what only it had and, once the outbox is empty, downloads everything again from cursor 0.
  Accepted for the beta; to be reviewed after it, because the whole data set travels again.

## References

- https://www.powersync.com/
- https://powersync.com/legal
- https://docs.powersync.com/client-sdks/orms/kotlin/room.md
- **Amendment proposed on 2026-12-08 (DEC-104, DEC-115):** writes to joint accounts do not use the outbox:
  they go online to their own endpoints and take the account's lock in the fixed order of shared
  things (ADR-0027, ADR-0030). Devices no longer rely on periodic downloads: they sync on opening, on a
  change notice, after uploading and every 12 hours (ADR-0029). Effective when those ADRs are accepted.
