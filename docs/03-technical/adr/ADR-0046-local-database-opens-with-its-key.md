# ADR-0046 — The local database opens with its key

- **Status:** proposed
- **Date:** 2026-12-31
- **Deciders:** product owner

## Context

ADR-0011 encrypts the local database with 32 random bytes kept in the Android Keystore's custody, and gives them to SQLCipher
as a passphrase. From a passphrase SQLCipher derives its key with 256,000 rounds of PBKDF2, at every start of the app and for
each connection it opens. The rounds make guessing slow when a person chose the passphrase; nobody can guess 32 random bytes,
so here they protect nothing and the user waits for them each time the app is opened, before anything of theirs can be drawn.

## Decision drivers

- NFR-PERF-001: from the icon to an interactive home in 2.0 s at most.
- NFR-SEC-004 and ADR-0011: the data on the phone stays encrypted with a key that only the phone has.
- BR-XCT-021: an update never makes the data of a phone unreadable.

## Options considered

### Option 1 — The 32 random bytes are the key itself

- SQLCipher takes a key of 32 bytes as it is (`x'…'`), and its authors recommend it for random keys.
- A phone in use has a database encrypted with the derived key. That key is worked out once, away from the thread that draws, proved
  to open the database and kept beside the passphrase in the same way; the next start uses it. The database is not written again.

### Option 2 — Fewer rounds

- One setting, but the database of every phone in use has to be encrypted again whole, with the app waiting.

### Option 3 — Keep the rounds and draw something meanwhile

- Nothing changes in the storage; the wait stays, only better hidden.

## Decision outcome

Chosen: option 1. What the phone keeps is as secret as before: the key is stored where the passphrase was, encrypted with a key that
never leaves the Android Keystore, and is never written to the logs.

## Consequences

- A new install has only the key. A phone in use keeps the passphrase too, which still opens the database if the key beside it does not.
- The first start after the update takes what it took; from the second one on the wait is gone.
- If neither the key nor the passphrase can be read, the database starts again empty and everything is downloaded, as before (BR-XCT-021).
- The tests on a device cover an install from before, a key that is not the one, and a Keystore that lost its own.
