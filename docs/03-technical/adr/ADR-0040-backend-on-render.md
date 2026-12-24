# ADR-0040 — Backend on Render

- **Status:** proposed
- **Date:** 2026-12-23
- **Deciders:** product owner (pending)
- **Supersedes, once accepted:** the hosting part of ADR-0009 (Cloud Run)

## Context

ADR-0009 chose Cloud Run. The backend that the published app uses runs on Render, which builds the
`Dockerfile` of this repository from `master`. The documents and the running system say different things.

## Decision drivers

- Zero cost during the beta; one container; HTTPS; WebSocket (ADR-0039); scheduled jobs by token (ADR-0023).

## Options considered

### Option 1 — Keep Render

- Already in use and known to work with the published app; deploys from `master`; WebSocket supported.
- A single instance; its limits and its behavior without traffic depend on the plan, so the health check
  call every 10 minutes stays necessary.

### Option 2 — Move to Cloud Run as ADR-0009 says

- Up to 2 instances and scale to zero.
- A migration with a new address, which needs a new version of the app, and no benefit during the beta.

## Decision outcome

Proposed: option 1. Render hosts the backend; Supabase keeps the database and the photos.

## Consequences

- ADR-0009, the architecture overview and the project setup name Render once this record is accepted.
- The code does not depend on the host: moving again only needs the container and its environment variables.
