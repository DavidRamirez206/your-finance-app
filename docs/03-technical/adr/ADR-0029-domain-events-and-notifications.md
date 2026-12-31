# ADR-0029 — Domain events, notifications and change notices

- **Status:** accepted
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

Shared things (ADR-0027, ADR-0030) and the chat (ADR-0028) change because of other people. Devices
must learn about it without polling (DEC-115), and notifications, pushes and live chat delivery must
not be coupled inside every service.

## Decision drivers

- FR-XCT-012, BR-NOT-002, BR-NOT-008, FR-NOT-006, FR-CHT-006, ADR-0012, ADR-0002.

## Options considered

### Option 1 — Observer: domain events after commit, three observers, FCM data messages

- **Backend:** services publish domain events (`TransactionRecorded`, `MembershipChanged`,
  `JointAccountOutflowRecorded`, `MessageSent`, `FriendRequestSent`, …) with Spring's `ApplicationEventPublisher`.
  Observers run with `@TransactionalEventListener(phase = AFTER_COMMIT)`, so nothing is announced for
  a transaction that rolled back:
  - **notifications:** creates the inbox entries and visible pushes the preferences allow (BR-NOT-002);
  - **change notice:** sends every other affected member a FCM data message without text
    (`{"type":"changes"}`), `collapse_key` = user id so a burst arrives as one, normal priority;
  - **live chat:** issues the `NOTIFY` of ADR-0028; chat pushes use high priority.
- **Device:** on a change notice, WorkManager enqueues the existing unique download (ADR-0002). The app
  also syncs on opening and after uploading its outbox, and a periodic WorkManager request runs every
  12 hours as a safety net. Screens observe Room through `Flow`; nothing polls the server. A sync that finds
  nobody inside (no session, an email still to be verified or a profile to be finished) ends there instead of
  being tried again: entering starts one (note of 2026-12-31).
- **Jobs:** the hourly and daily jobs (ADR-0023) only produce notifications due at a set time.
- **Pros:** decoupled observers; no polling; consistent with transactions.
- **Cons:** an event published after commit can be lost if the instance stops right then; the
  12-hour sync and the next opening repair it.

### Option 2 — Device polling of the change feed

- **Cons:** battery and requests for nothing; rejected by DEC-115.

## Decision

Option 1, accepted on 2026-12-08 as asked by the product owner (DEC-115), with the adjustments of DEC-117 to DEC-120 (DEC-116).

## Consequences

- **Positive:** other people's changes arrive in seconds; jobs shrink.
- **Negative / trade-offs:** at-most-once announcements, repaired by the safety sync.
- **Follow-up work:** ADR-0002 and ADR-0012 get notes pointing here.

## Amendment

- **2026-12-23 (DEC-217):** without a chat there is no live chat delivery nor chat pushes; the rest stays the same.
