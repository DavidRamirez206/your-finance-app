# ADR-0018 — Continuous integration and delivery

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Two repositories (ADR-0016): the backend repository with `rules`, `backend` and `docs`, and the Android
repository. Free hosting for the beta with nightly database backups (ADR-0009).

## Decision drivers

- Zero cost during the beta; reproducible builds; tests on every change.

## Options considered

### Option 1 — GitHub Actions in each repository

**Backend repository**
- On every pull request: build, `rules` and `backend` tests (backend integration tests against PostgreSQL in a container), lint.
- On merge to the main branch: publish a new `rules` version when it changed; build the backend image with Jib and deploy it to Cloud Run.
- Nightly: encrypted database dump kept 7 days.

**Android repository**
- On every pull request: build, unit tests, lint, translation check, contract tests against the published API contract.
- On merge to the main branch: build and upload to the Play Console internal testing track.
- Nightly: instrumented and performance tests on an emulator.

- **Pros:** integrated with each repository; free allowance for small projects (to be confirmed for the repositories' visibility when configuring).

### Option 2 — Google Cloud Build

- **Pros:** same cloud as Cloud Run.
- **Cons:** separate from the repositories; smaller free allowance for Android builds.

## Decision

Accepted on 2026-12-07: Option 1, keeping the monthly minutes under the free allowance by running
instrumented tests nightly instead of on every change.

## Consequences

- **Positive:** automatic tests and deployments in both repositories.
- **Negative / trade-offs:** if the free allowance is exceeded, nightly jobs are the first to cut.

## Update 2026-12-13 — Render

The backend runs on Render (Dockerfile at the repository root) instead of Cloud Run. GitHub Actions
(`.github/workflows/ci.yml`) runs the `rules` and `backend` tests on every pull request and on every push
to `master`; Render's Auto-Deploy is set to "After CI checks pass", so `master` is deployed only when the
tests pass. The Android repository runs its unit tests the same way, building `rules` from a checkout of
this repository. Uploading to the Play Console stays manual for the beta.

## Update 2026-12-29 — Database

On `master`, the same check updates the database after the tests, before Render deploys (ADR-0042).
