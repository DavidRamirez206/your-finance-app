# ADR-0037 — Sounds in silent and vibrate mode

- **Status:** accepted
- **Date:** 2026-12-10
- **Deciders:** product owner
- **Supersedes:** the silent-mode rule of ADR-0034

## Context

On the first phone test the product owner found the app silent on a phone in silent mode and asked for the
sounds to play at every moment, as part of the lively feel the client wants (DEC-160, ADR-0034).

## Decision

The app's sounds play whatever the phone's ringer mode is, silent and vibrate included. They stop only when
the user turns them off in the app's settings or lowers the phone's media volume, the volume they play on
(usage "game", ADR-0034). Every other part of ADR-0034 stays.

## Consequences

- A phone in silent mode still plays the app's sounds at the media volume; the settings switch is the way to
  silence them in the app.
- The app no longer reads the ringer mode.
