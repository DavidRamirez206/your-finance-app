# ADR-0030 — Generic sharing: memberships, invitations and approval events

- **Status:** proposed
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

Shopping lists, groups, joint accounts, shared goals and shared fixed expenses all have an owner,
members, invitations to friends, a limit of 10 people, succession to the longest-standing member and
the same treatment when someone deletes their data (DEC-104 to DEC-107, DEC-112, DEC-114). Lists and
groups already have their own member tables (`list_member`, `grp_member`).

## Decision drivers

- BR-SHR-001 to BR-SHR-007, BR-SOC-005, ADR-0002 (lock order), ADR-0022 (row level security).

## Options considered

### Option 1 — One membership table and one invitation table for every kind

- **Tables:** `membership (kind, thing_id, user_id, role, joined_at)` with `kind` in `list`, `group`,
  `account`, `goal`, `shared_plan`; `invitation (id, kind, thing_id, inviter_id, invitee_id, state,
  created_at, answered_at)`. A partial unique index keeps one pending invitation per thing and invitee
  and one owner per thing. `list_member` and `grp_member` are migrated into `membership` by `data.sql`
  and dropped once empty.
- **Checks in the database:** a trigger refuses an invitation when the invitee is not a friend of the
  inviter or either blocked the other, and when members plus pending invitations reach 10.
- **Security:** `app.is_member(kind, thing_id)` (security definer) backs the policies of every shared
  table; the sharing views of ADR-0022 use it.
- **Locks:** a write to a shared thing takes the user's lock, then the lock of `(kind, thing_id)` in
  ascending order of kind and id (ADR-0002); the change feed takes the same locks before reading.
- **Approval events:** `approval_event (id, account_id, requester_id, outflow jsonb, state, closes_at)`
  and `approval_vote (event_id, user_id, approve)`. Each vote re-evaluates the event in the same
  transaction; reaching the threshold records the outflow there (ADR-0027). Expiry is evaluated when
  the event is read or voted, and by the hourly job only to notify (no state is lost if it runs late).
- **Succession and deletion:** `app.hand_over(user)` is called by `app.delete_own_data()` and
  `app.delete_own_profile()`; it promotes the member with the earliest `joined_at`, deletes things left
  empty, turns a one-person joint account into an ordinary account, cancels invitations, and clears
  authorship as ADR-0027 says. All of it in the caller's transaction.
- **Pros:** one implementation, one set of tests, one policy helper.
- **Cons:** a migration of the existing member tables.

### Option 2 — A member table per kind

- **Cons:** five copies of the same rules, policies and deletion code.

## Decision

Option 1, proposed on 2026-12-08 as asked by the product owner (DEC-107); waiting for acceptance.

## Consequences

- **Positive:** sharing rules live in one place.
- **Negative / trade-offs:** `data.sql` migration of `list_member` and `grp_member`; every shared
  table's policies are rewritten with `app.is_member`.
