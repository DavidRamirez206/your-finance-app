# ADR-0033 — Motion with Compose, Lottie for celebrations

- **Status:** accepted
- **Date:** 2026-12-09
- **Deciders:** product owner

## Context

Very fluid animations, comparable to Duolingo, are a strong client demand (SRC L446, D29). Most motion is
interface motion (presses, lists, transitions); a few moments are celebrations (a goal reached, the streak
growing, a debt closed).

## Options considered

### Option 1 — Compose animation APIs only
- **Cons:** rich celebration scenes (confetti, characters) are costly to draw by hand.

### Option 2 — Compose for interface motion, Lottie for celebrations
- **Pros:** springs and shared transitions natively; celebrations as small vector animations.
- **Cons:** one more library (`com.airbnb.android:lottie-compose`).

## Decision

Option 2, accepted on 2026-12-09:

- Interface motion with Compose (springs, shared elements, staggered lists).
- Lottie only for celebrations: goal reached, streak increased, debt closed.
- Every animation file is bundled in the app, never downloaded, under a license that allows commercial use,
  and recorded in the credits file (`app/src/main/assets/credits.md`).
- Inspired by Duolingo's feel, never copying its sounds, characters or animations.
- Everything respects the system's "remove animations" setting: with it on, motion becomes instant and
  celebrations show a still frame.

## Notes

- 2026-12-31: the streak is celebrated with Compose alone (DEC-317). Its flame is the same one before, during and
  after the celebration, which a separate file cannot do. No celebration has needed a Lottie file yet, so the
  library is not in the app; it enters with the first one that does.
