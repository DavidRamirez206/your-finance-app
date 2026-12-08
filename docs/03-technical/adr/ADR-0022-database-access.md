# ADR-0022 — Database access and row level security

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The database is PostgreSQL on Supabase (ADR-0008, ADR-0009). Supabase publishes the `public` schema
through its Data API to anyone holding the project's public key. Users sign in with Firebase
Authentication (ADR-0010) and only the backend talks to the database (ADR-0007), so Supabase's
`auth.uid()` is not available for row level security.

## Decision drivers

- No data reachable through Supabase's public API.
- A second barrier if a backend query forgets to filter by user.
- Lists and groups shared between users (SHP, GRP).

## Options considered

### Option 1 — Own schema, backend roles and a per-transaction user setting

- Tables in the schema `app`, not exposed by the Data API; no privileges for `anon`, `authenticated` or `service_role`.
- Role `yfa_backend` for requests: in each transaction the backend runs `set_config('app.user_id', <user>, true)`; policies allow that user's rows and the lists and groups the user belongs to.
- Role `yfa_system` for scheduled jobs and cross-user steps, with policies that allow every row.
- Rows of one user reference each other through composite keys (user_id, id).
- Sharing views (`user_directory`, `shared_account`, `shared_transaction`) expose read-only projections of other users' data under explicit filters.

### Option 2 — Supabase API with Firebase tokens (third-party auth)

- **Cons:** the app would talk to the database directly, contradicting ADR-0007 and ADR-0009.

## Decision

Option 1, chosen by the product owner. Implemented in `src/backend/src/main/resources/db/data.sql`.

## Consequences

- **Positive:** two independent barriers (backend checks and row level security); nothing exposed through the Data API.
- **Negative / trade-offs:** every backend transaction must set `app.user_id`; a forgotten setting returns no rows instead of wrong rows.

## Amendment proposed on 2026-12-08

- Each backend instance keeps one extra connection for `LISTEN chat` (ADR-0028), through a direct
  connection or Supabase's session pooler; the transaction pooler cannot be used for it. Joint accounts
  and every shared thing are read through `app.is_member` (ADR-0027, ADR-0030). Effective when those ADRs
  are accepted.
