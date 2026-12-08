# ADR-0016 — Repository structure

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The Android app and the backend share a pure-Kotlin rules module (ADR-0007). Documentation already lives
in `docs/`. The product owner wants the backend and the app in separate repositories.

## Decision drivers

- Backend and app versioned, built and released independently.
- NFR-MAINT-001 — one implementation of the shared rules.

## Options considered

### Option 1 — Monorepo with one Gradle build

- **Pros:** rules, app and backend change together in one commit.
- **Cons:** backend and app releases are coupled; not what the product owner wants.

### Option 2 — Two repositories; the rules module published from the backend repository

- **Pros:** independent repositories and pipelines; the rules still have one implementation.
- **Cons:** a rule change needs a new rules version and an update of the app's dependency.

### Option 3 — Three repositories (backend, app, rules)

- **Cons:** one more repository and pipeline to maintain for a small module.

## Decision

Option 2, chosen by the product owner:

```
your-finance-app/                 backend repository (this one)
├── settings.gradle.kts           Gradle build with two modules
├── src/rules/                    pure Kotlin (JVM) library: money, expressions, periods, recurrence,
│                                 amortization, balance and latest-transaction checks, statistics formulas
├── src/backend/                  Spring Boot service (Cloud Run); its src/main/resources/db/data.sql is the
│                                 only database script: idempotent schema, security and catalogs (ADR-0022)
├── docs/                         requirements, specification, technical decisions, API contract
└── .github/workflows/            CI for rules and backend (ADR-0018)

your-finance-app-android/         app repository
├── settings.gradle.kts
├── app/                          Android application (Jetpack Compose), application id com.yourfinanceapp
└── .github/workflows/            CI for the app (ADR-0018)
```

- Kotlin packages start with `com.yourfinanceapp` (`com.yourfinanceapp.rules`, `com.yourfinanceapp.backend`, `com.yourfinanceapp.app`).
- `rules` depends on nothing but the Kotlin standard library and `java.math`/`java.time`.
- `rules` is published as a versioned Maven artifact to the backend repository's package registry
  (GitHub Packages) on every merge that changes it; versions follow semantic versioning.
- The app depends on a fixed `rules` version and updates it deliberately. The backend always uses the
  `rules` module of its own commit.
- A rule change that affects validation is released in this order: `rules` version, backend, app. The
  backend accepts commands from the previous app version until the beta testers have updated.
- The API contract (commands and change feed) is described in `docs/03-technical/architecture.md` and
  checked by contract tests in both repositories.
- Documentation stays in the backend repository.

## Consequences

- **Positive:** independent releases; the acceptance criteria about rules run once, in `rules`.
- **Negative / trade-offs:** reading the package registry needs a token in the app's CI and on developer machines.
- **Follow-up work:** convert `rules` to a Kotlin Multiplatform module if an iOS app is approved.
