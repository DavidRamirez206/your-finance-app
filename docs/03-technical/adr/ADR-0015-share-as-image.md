# ADR-0015 — Share a card as an image

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Dashboard and statistics cards are shared as images through the device's share sheet, masking amounts
when hide amounts is on (FR-XCT-004, BR-XCT-011).

## Decision drivers

- NFR-COMP-002, NFR-PRIV-003.

## Options considered

### Option 1 — Render the card composable off-screen to a bitmap, share through a content provider

- The card is drawn with the same composable used on screen, in a fixed width, with hide amounts applied, into a bitmap; saved as PNG in the app cache; shared with the system share sheet through a file provider; the cache is cleared after sharing.

- **Pros:** what is shared matches what is shown; no extra permissions.

### Option 2 — Screenshot of the visible screen

- **Cons:** includes unrelated content and system bars; depends on scroll position.

## Decision

Accepted on 2026-12-07: Option 1.

## Consequences

- **Positive:** consistent, privacy-safe images.
- **Negative / trade-offs:** charts must support off-screen rendering.
