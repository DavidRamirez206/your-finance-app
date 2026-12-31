# ADR-0006 — Android client framework

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The app is Android only (ADR-0001), must feel as fluid as Duolingo (NFR-UX-001), works offline with a
local database (ADR-0002), and switches theme, dark mode and language without losing state (NFR-REL-001).

## Decision drivers

- NFR-UX-001, NFR-UX-002, NFR-PERF-001 to NFR-PERF-004, NFR-REL-001, NFR-COMP-001.
- Native background work (WorkManager), Room, biometrics, share sheet, push.
- A possible iOS version later.

## Options considered

### Option 1 — Kotlin + Jetpack Compose (native)

Google's recommended UI toolkit for Android, with a full animation API and native performance.

- **Pros:** best performance and platform integration; first-class Room, WorkManager, biometrics; Kotlin shared with the backend rules module (ADR-0007); a future iOS UI can reuse the Kotlin rules through Kotlin Multiplatform.
- **Cons:** an iOS version would need its own UI (or Compose Multiplatform).

### Option 2 — Flutter (Dart)

- **Pros:** one codebase for Android and iOS; good animation tooling.
- **Cons:** cross-platform benefit unused for now; rules cannot be shared with a Kotlin backend; platform features through plugins.

### Option 3 — React Native (Expo)

- **Pros:** reuses JavaScript experience; one codebase for both platforms.
- **Cons:** animation and list performance need extra care; offline database and background work rely on third-party modules.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1. With Android as the only target and animation fluidity as a hard requirement, native Compose
gives the best result, and Kotlin lets the app and the backend share the business rules.

Baseline: Kotlin, Jetpack Compose with Material 3, unidirectional data flow (ViewModel + StateFlow),
Room, WorkManager, Hilt for dependency injection, a Kotlin HTTP client, minimum API 26, Baseline
Profiles for startup and scrolling.

## Consequences

- **Positive:** native fluidity and tooling (frame metrics, Macrobenchmark).
- **Negative / trade-offs:** iOS later means a second UI.
- **Follow-up work:** UI architecture and design system in the screens phase.

## Implementation notes

- The "Kotlin HTTP client" of the baseline is OkHttp, with kotlinx.serialization for JSON.
- Versions in use: Kotlin 2.3.21 (the same in the backend repository, so `rules` is compiled with one
  version in both), KSP 2.3.6, Hilt 2.59.2, Room 2.7.2, Android Gradle Plugin 9.2.1 with Gradle 9.4.1
  and the Firebase BoM 35.2.0, which needs Kotlin 2.3 or later. The Android plugin compiles Kotlin itself, with
  the version declared in the root build script.
- R8 shrinks code and resources together (optimized resource shrinking, the default since version 9 of the
  Android plugin).
- Since that version R8 also removes what is only used by its name, and the app opens as always without it:
  - the constructor of a class that a rule keeps without naming it. WorkManager creates one of its classes that way: every
    one-time work ended as failed before it started, and the synchronization is one. `app/proguard-rules.pro` names it;
  - the resources whose name is worked out in the code: the names of the default categories, the sounds and the client that
    signs in with Google, besides the icons. `res/raw/keep.xml` names them all, and a test fails when one is missing there.
- The release workflow looks for all of them in the bundle for Google Play and in the package to install, and publishes
  nothing without them (`.github/scripts/check-package.sh`). The smoke test of the optimized build does its work in the background, as the app does.
- The app draws behind the system bars on every Android version. The transparent bars come from the theme of the
  window, not from `enableEdgeToEdge`, whose calls to color them are deprecated since Android 15.
- In the debug variant only, the app may talk to a backend over plain HTTP on a developer machine
  (`http://10.0.2.2:8080` from the emulator, or an address of the local network set from the debug
  screen), through a network security configuration that exists only in that variant.

## References

- https://developer.android.com/blog/posts/android-ui-development-is-compose-first
