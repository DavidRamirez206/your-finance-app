# ADR-0041 — Widgets of the phone's home screen

- **Status:** accepted
- **Date:** 2026-12-26
- **Deciders:** product owner (accepted on 2026-12-26)

## Context

FR-HOM-015 asks for widgets that show the user's money and start recording a transaction. A widget is
drawn by the phone's launcher, outside the app's process, from a description the app hands over.

## Decision drivers

- BR-HOM-007: figures that must not be seen never leave the app.
- ADR-0013 (language of the app, not of the phone) and ADR-0032 (own theme).
- NFR on size and dependencies: two small widgets.

## Options considered

### Option 1 — The platform's widgets (`AppWidgetProvider`, `RemoteViews`)

- No new dependency; works from the minimum Android version of the app.
- Layouts in XML, the only ones of the app; colors set by code to follow the theme.

### Option 2 — Jetpack Glance

- Layouts written like the rest of the screens.
- A new library, with its own components and theme, for two widgets.

## Decision outcome

Chosen: option 1. `MoneyWidgets` computes with the same use cases as the home and draws both widgets.
They are drawn again when the user leaves the app and, by the system, every 4 hours; nothing runs when
there is no widget. Their buttons open the app's only activity with the type of transaction to record,
which waits until the app is unlocked and signed in. Nothing is recorded from the widget itself.

## Consequences

- A change that arrives while the app is closed shows in the widget at the next opening or within 4 hours.
- A third widget with lists or charts would be a reason to review option 2.
