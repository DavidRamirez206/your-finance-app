# ADR-0001 — Target platform

- **Status:** accepted
- **Date:** 2026-12-06
- **Deciders:** product owner

## Context

The meeting notes never state target platforms; Android, iOS and web are only mentioned as references for a
color picker. The product owner decided the first release.

## Decision drivers

- DEC-029 — Android only for now.
- NFR-UX-001 — very fluid animations are mandatory.
- CON-002 — offline-first with a backend.

## Options considered

### Option 1 — Android only

- **Pros:** one platform to polish; native tooling and performance.
- **Cons:** iOS users wait.

### Option 2 — Android and iOS from the start

- **Pros:** larger audience.
- **Cons:** more effort and testing before launch; not requested.

## Decision

Option 1: the client app targets Android phones only. iOS and web are out of scope. Tablets are not
optimized but must not break.

## Consequences

- **Positive:** all effort goes to one platform and to the animation quality the client demands.
- **Negative / trade-offs:** a future iOS version needs its own UI; business rules shared in Kotlin (ADR-0007) reduce that cost.
- **Follow-up work:** ADR-0006 chooses the Android framework.
