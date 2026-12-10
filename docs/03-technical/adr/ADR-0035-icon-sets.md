# ADR-0035 — Icon sets

- **Status:** accepted
- **Date:** 2026-12-09
- **Deciders:** product owner

## Context

Every icon key (ADR-0021, BR-XCT-015) needs a neutral and a feminine version that work in light and dark
mode and take the theme's color or the color the user chose.

## Options considered

- **Material Symbols Rounded** (Apache 2.0): covers 236 of the 261 keys.
- **Tabler Icons** (MIT): covers 240 before removing repeats; its round-capped 24 dp line style matches the
  rounded design.

## Decision

Accepted on 2026-12-09:

- Neutral icons from Tabler Icons (MIT), as vector drawables tinted at run time; the keys it does not cover
  (the profile avatars, car insurance and vow) are drawn in the same style. Within the category picker no
  icon repeats.
- Feminine icons are drawn for the app: the same identifier as the neutral one, decorated with flowers,
  hearts, sweets or stars, in one or two tones taken from the theme or the user's color, never fixed colors.
  A sample of 10 to 15 is approved on the components page before the rest are drawn.
- The licenses of every set go in the credits file.
- Colors per theme and mode (DEC-161): neutral icons are green #00943e in light mode and #eceef1 in dark mode;
  feminine icons are Raspberry + Orchid (#c94f7c + #f292d3) in light mode and, in dark mode, the pair the
  user chooses in settings (Rose + Honey, Lilac + Heaven or Orchid + Lavender, the default). A color the user
  chose for a category or account takes precedence over the theme's.
