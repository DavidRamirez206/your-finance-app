# ADR-0023 — Authentication of scheduled job calls

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

A scheduler calls the backend's job endpoints (`POST /internal/jobs/…`, ADR-0009): the daily
exchange-rate job (ADR-0005) and, later, the hourly reminders. These endpoints act on every user's data
through the `yfa_system` role (ADR-0022), so only the scheduler may call them. They are not called by
the app and carry no Firebase token (ADR-0010).

## Decision drivers

- ADR-0005, ADR-0009, ADR-0022; NFR-SEC (no secret in the repositories, nothing sensitive in logs).
- Works the same on a developer machine and on Cloud Run; free; little code.

## Options considered

### Option 1 — Shared secret in a header

The scheduler sends a secret in the `X-Jobs-Token` header; the backend compares it with its own copy.

- **Pros:** one environment variable; independent of the hosting provider; testable locally.
- **Cons:** a long-lived secret that must be rotated by hand in two places.

### Option 2 — OIDC token of Cloud Scheduler

Cloud Scheduler signs each call with a Google identity token for a service account; the backend
verifies signature, audience and service account.

- **Pros:** no shared secret; short-lived tokens.
- **Cons:** tied to Google Cloud; more code and configuration; harder to exercise locally.

## Decision

Accepted on 2026-12-07: Option 1.

- Header `X-Jobs-Token`; value from the environment variable `YFA_JOBS_TOKEN` only, never from a file in
  a repository.
- The token is 256 random bits (for example `openssl rand -hex 32`).
- Comparison in constant time (`MessageDigest.isEqual`).
- A missing or wrong token answers `401` with no body and no detail. An empty `YFA_JOBS_TOKEN` refuses
  every call.
- The token is never written to logs, neither the expected one nor the one received.

## Consequences

- **Positive:** the same mechanism everywhere; nothing else to operate.
- **Negative / trade-offs:** rotation is manual: set the new value in the backend and in the scheduler.
- **Follow-up work:** Option 2 remains the path if the service ever needs calls it can attribute to a
  Google identity; it can be added next to the header without changing the endpoints.

## Implementation notes

- 2026-12-07, product owner: two jobs, `POST /internal/jobs/hourly` (every hour on the hour: every
  scheduled notification, BR-NOT-005, BR-NOT-006) and `POST /internal/jobs/daily` (rates and the horizon
  of planned payments). An earlier job every 15 minutes for reminders was removed.
- The scheduler is cron-job.org during the beta, sending `X-Jobs-Token`; no Cloud Scheduler and no
  scheduler inside the service. On a developer machine the jobs are called by hand with `curl`
  (`src/backend/README.md`).
- 2026-12-09, product owner: the daily job runs at 12:15 in Bogotá (17:15 UTC), after the daily
  publication of the exchange rates (ADR-0005); the hourly one at minute 0. On the local test server the
  same times are set in crontab (`scripts/local-jobs.sh`, README "Local test server").

## References

- https://docs.cloud.google.com/scheduler/docs/http-target-auth

## Amended by ADR-0043 (2026-12-30)

The backend runs its own jobs, so no scheduler has to call these endpoints. They stay, with the same token, to run a
job by hand.
