# ADR-0034 — Sounds and haptics

- **Status:** accepted; its silent-mode rule superseded by ADR-0037
- **Date:** 2026-12-09
- **Deciders:** product owner

## Context

The client wants the app to have sounds and not feel rigid (DEC-160). Sounds must never surprise someone
whose phone is silent.

## Decision

Accepted on 2026-12-09:

- Short sounds for saving, deleting, errors, notices, celebrations (goal, streak, debt closed), chat
  messages sent and received, and button taps; played with `SoundPool` from files bundled in the app.
- On by default, but silent while the phone is in silent or vibrate mode; a setting turns them off.
- They play on the media volume (usage "game", content "sonification"), not the "system sounds" volume,
  which many phones keep at 0; silent and vibrate modes are checked by the app itself.
- Haptics follow the system's touch feedback setting.
- Files: OGG Vorbis, mono, 44.1 kHz, loudness normalized to -16 LUFS integrated with peaks under -1 dBTP,
  no silence at the start, at most 1 s except celebrations (at most 2.5 s).
- Only licenses that allow commercial use without attribution in the app UI: CC0 first; each file recorded
  in the credits file with its source and license. Not accepted: CC BY-NC, "personal use only", or files
  ripped from other apps or games.
