# ADR-0038 — Exchange rates fetched by the backend every 8 hours

- **Status:** accepted
- **Date:** 2026-12-13
- **Deciders:** product owner

## Context

ADR-0005 and ADR-0023 have an external scheduler call `POST /internal/jobs/daily`, which fetches the rates
once a day. Nothing calls it on a developer machine, and a currency added between two runs waited for the
next one (DEC-200 added the refresh on demand). The product owner wants the rates to reach the app
several times a day without anything to operate outside the backend.

## Decision drivers

- DEC-200; ADR-0005, ADR-0023, ADR-0029 (data messages that tell devices to download).
- The same behaviour locally and in the hosted service, which runs all the time.
- Nothing new to install or pay for.

## Options considered

### Option 1 — The backend schedules the rates itself

A task inside the backend runs the rates part of the daily job every 8 hours, and when it stored new rates
it tells the devices to download (ADR-0029).

- **Pros:** no outside scheduler; works the same everywhere; no secret kept elsewhere.
- **Cons:** if several instances ran, each would run it; the job is idempotent, so it only costs calls to
  the provider. A stopped instance runs it when it starts again.

### Option 2 — The external scheduler calls the daily endpoint three times a day

- **Pros:** no code.
- **Cons:** needs a scheduler configured with the jobs token in each environment; nothing runs locally.

## Decision

Accepted on 2026-12-13: Option 1, for the rates only.

- The task starts 1 minute after the backend starts and then runs every 8 hours (fixed delay).
- It runs the same rates step as the daily job (`RatesJob.run`).
- When it stored at least one rate, every user with a registered device gets a change notice (ADR-0029),
  so the app downloads the new rates.
- `yfa.rates.schedule.enabled` turns it off (tests).
- The daily and hourly endpoints stay as they are (ADR-0023), including the rates step of the daily job.

## Consequences

- **Positive:** rates at most 8 hours old without anything outside the backend.
- **Negative / trade-offs:** one change notice per user every time new rates arrive.
- **Follow-up work:** none.

## Extended by ADR-0043 (2026-12-30)

The other jobs are also scheduled inside the backend.
