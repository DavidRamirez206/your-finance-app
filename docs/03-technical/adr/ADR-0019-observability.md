# ADR-0019 — Observability

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Crash-free sessions must be measured (NFR-REL-002) without personal or financial data (NFR-OBS-001),
at no cost during the beta.

## Decision drivers

- NFR-REL-002, NFR-OBS-001, ADR-0009 (zero cost).

## Options considered

### Option 1 — Firebase Crashlytics (app) + structured logs in Cloud Run (backend)

- Crash reports and non-fatal errors from the app, with custom keys limited to screen, app version and error codes; no amounts, names, notes or emails.
- Backend logs in JSON with request id, command type and outcome; personal fields never logged; error-rate alert.

- **Pros:** same Firebase project as authentication and push; no extra vendor.

### Option 2 — Self-hosted or third-party monitoring

- **Cons:** cost or operation during the beta.

## Decision

Accepted on 2026-12-07: Option 1, with a scrubbing test that fails if a log or report contains an amount or an email pattern.

## Consequences

- **Positive:** stability measured from day one.
- **Negative / trade-offs:** limited dashboards compared to paid tools.
