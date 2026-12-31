# ADR-0036 — Screen navigation

- **Status:** accepted
- **Date:** 2026-12-09
- **Deciders:** product owner

## Context

The screens (phase 6) need a back stack, transitions that feel fluid and playful (ADR-0033, SRC L446), the
system back gesture with its predictive animation, state kept across configuration changes, and entry
points from notifications (ADR-0029).

## Options considered

- **Navigation 3** (`androidx.navigation3`, Jetpack, stable): the back stack is a list owned by the app;
  each entry's transition is set by the app; predictive back is built in.
- **Navigation Compose** (`androidx.navigation:navigation-compose`): well proven, typed routes through
  kotlinx.serialization; transitions are set per destination with less control over the stack.
- **An own back stack** on `AnimatedContent`: no dependency, but back gestures, saved state and deep links
  would be written by hand.

## Decision

Accepted on 2026-12-09:

- Navigation 3 (`navigation3-runtime` and `navigation3-ui` 1.2.2), with `lifecycle-viewmodel-navigation3`
  so each screen's view model lives as long as its entry.
- Routes are `@Serializable` Kotlin types, so the back stack is saved and restored with the app's state.
- Transitions come from the motion tokens of ADR-0033 and are instant when the phone reduces motion.

## Consequences

- Navigation 3 needs `compileSdk` 36 and Compose 1.10: the app moves to `compileSdk` 36 (the target SDK
  does not change), Compose BOM 2026.06.01 (Compose 1.11) and activity-compose 1.13.0. Later BOMs need
  `compileSdk` 37 and Android Gradle plugin 9, a separate upgrade (the plugin is at 9 since 2026-12-30; `compileSdk`
  stays at 36).
- Notifications open a screen by placing its route on the stack.
