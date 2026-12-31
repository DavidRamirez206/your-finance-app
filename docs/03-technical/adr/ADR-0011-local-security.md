# ADR-0011 — App lock and local data protection

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

PIN or fingerprint lock (FR-SET-006); financial data stored on the device for offline use (ADR-0002).

## Decision drivers

- NFR-SEC-004, NFR-SEC-005; BR-SET-005.

## Options considered

### Option 1 — Platform keystore + biometric prompt + encrypted local database

- PIN hashed with a slow key-derivation function and a random salt; the hash and salt stored in app-private storage encrypted with a key from the Android Keystore.
- Fingerprint through the system biometric prompt, unlocking the same Keystore key.
- The local database encrypted with a key held in the Keystore (SQLCipher-compatible Room setup).
- App data excluded from cloud backups and device transfers.

- **Pros:** standard, hardware-backed where available.
- **Cons:** encrypted database adds a small performance cost (to be measured against NFR-PERF-002).

### Option 2 — Lock screen only, unencrypted database

- **Cons:** data readable on rooted devices or from unencrypted backups.

## Decision

Accepted on 2026-12-07: Option 1; if encryption costs more than 20% on the search benchmark, revisit with the data in hand.

## Consequences

- **Positive:** data protected at rest on the device.
- **Negative / trade-offs:** a forgotten PIN requires signing in again (BR-SET-005), which re-downloads data.

## Implementation notes

- The encrypted database is Room over SQLCipher for Android. Its key is random, created on first
  use and stored in app-private storage that is not backed up, encrypted with an AES-GCM key of the
  Android Keystore. Until ADR-0046 it was given to SQLCipher as a passphrase.
- Local schema versions: from the first version that reaches beta users every change has a Room migration
  with its test; only the debug variant may delete the local database and download it again, and it
  logs whether changes that were never uploaded are lost.
- The fingerprint uses the system biometric prompt through `androidx.biometric` (strong biometrics only);
  where the device has none, the fingerprint is not offered (BR-SET-005).

