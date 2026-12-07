# ADR-0021 — Icons

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The app uses icons for almost everything: categories, accounts and account types, goals, profile icons,
notifications and menus (BR-XCT-014). Categories need a varied catalog grouped by theme (FR-CAT-009,
BR-CAT-010); every icon changes with the neutral or feminine theme (BR-XCT-015); and each user can change the icon of any category, default ones included (BR-CAT-009).

## Decision drivers

- Offline use (NFR-OFFL-001); zero storage cost (ADR-0009); crisp rendering at any size and in both themes.

## Options considered

### Option 1 — Vector icons bundled in the app, referenced by stable keys

- Icons are vector resources inside the app. Every icon key has two versions, neutral and feminine (BR-XCT-015); the app draws the version of the current theme.
- Until the screens phase, every feminine version is identified by the tag `feminine`: in the catalog (`variant = feminine`) and in the resource name (suffix `_feminine`, for example `cat_food_groceries` and `cat_food_groceries_feminine`). A feminine version may temporarily reuse the neutral drawing; a build check lists the keys whose feminine version is still a placeholder.
- If a feminine version is missing, the neutral one is shown.
- Stored data keep only a stable key such as `cat.food.groceries`; keys are never renamed or reused.
- The category catalog is a list in the app: key, theme, and search words in both languages.
- An unknown key (data from a newer app version) is shown with a generic icon until the app is updated.
- The backend validates only the key's format, not the catalog, so the app can add icons without a backend release.
- The icon set must allow bundling in a commercial app; Material Symbols (Apache License 2.0) is the default candidate, completed with own icons where needed. The final set is chosen in the screens phase.

- **Pros:** works offline; no downloads; no storage; consistent look.
- **Cons:** new icons need an app update.

### Option 2 — Icons downloaded from storage

- **Cons:** needs connectivity and storage; contradicts BR-XCT-014.

## Decision

Option 1, chosen by the product owner.

## Consequences

- **Positive:** icons always available; data stay small.
- **Negative / trade-offs:** the catalog grows only with app releases; every icon is drawn twice.
- **Follow-up work:** drawings, feminine designs and the icon set in the screens phase. The keys, themes and default icons are listed in `../icon-catalog.md` (258 keys, 516 resources with the feminine versions).
