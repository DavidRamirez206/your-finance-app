# ADR-0013 — Internationalization

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

English by default, Spanish available, switchable at runtime without losing state (FR-XCT-009,
NFR-REL-001); default categories, notifications and emails translated; number format chosen by the
user, not by the language (BR-SET-003).

## Decision drivers

- NFR-I18N-001, NFR-REL-001.

## Options considered

### Option 1 — Android string resources + per-app language + server-side message catalogs

- App texts in `values/` (English) and `values-es/` (Spanish); runtime switch with the platform's per-app language API, which recreates screens while ViewModels keep state.
- Default categories stored with a stable key; their names come from resources until renamed (BR-CAT-007).
- Notification texts rendered by the backend from message catalogs in both languages, using the user's language.
- Number and date formatting through one formatter that takes the user's number format and the language's date conventions.
- A build check fails on missing translations.

- **Pros:** standard tooling; state preserved across switches.

### Option 2 — Own translation layer

- **Cons:** reinvents platform features.

## Decision

Accepted on 2026-12-07: Option 1.

## Consequences

- **Positive:** complete, checked translations.
- **Negative / trade-offs:** every new text needs both languages before merging.
