# ADR-0032 — UI foundation: Material 3 with an own theme

- **Status:** accepted
- **Date:** 2026-12-09
- **Deciders:** product owner

## Context

Phase 6 builds the screens with Jetpack Compose (ADR stack). The client wants a professional, playful,
rounded design in two themes (neutral and feminine), light and dark, that never collides with the status
bar, the navigation bar, the keyboard or curved screen edges (DEC-160).

## Decision drivers

- DEC-131 (Plus Jakarta Sans), DEC-160 (colors and text rule), BR-XCT-015 (icons per theme), BR-SET-001
  (switching themes never closes the app), accessibility.

## Options considered

### Option 1 — Compose Material 3 as the base, with an own theme
- Accessibility, insets, semantics and state handling come from Material 3; colors, shapes, typography and
  motion are entirely ours through `MaterialTheme` and our own components on top.
- **Pros:** mature, maintained, small risk. **Cons:** defaults must be overridden everywhere they show.

### Option 2 — Components written from scratch on Compose foundation
- **Pros:** total control. **Cons:** accessibility and edge cases redone by hand; slower.

## Decision

Option 1, accepted on 2026-12-09: Material 3 of Compose with a theme of our own. No Material default color,
shape or typeface reaches a screen: every component goes through the app's design system.

## Consequences

- The design system (`ui.theme`, `ui.components`) wraps Material 3; screens never call Material components
  directly where an own component exists.
- A debug-only components page shows every component in the four combinations of theme and mode, with the
  contrast report of DEC-160.
