# ADR-0025 — Recent sign-in for deletions

- **Status:** accepted
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

Deleting all data or the profile asks for the user's password (BR-SET-008, DEC-094). The backend never
receives passwords: it only verifies Firebase ID tokens (ADR-0010), and users who signed in with Google
have no password at all.

## Decision drivers

- BR-SET-008, DEC-094, FR-SET-009, FR-SET-010; NFR-SEC (no password handled by the backend).

## Options considered

### Option 1 — The app signs in again; the backend checks how recent the sign-in is

- The app signs in again with Firebase Authentication just before the deletion: email and password, or the
  Google account. A wrong password fails on the device and nothing is sent.
- The ID token carries `auth_time`, the moment of that sign-in. `POST /v1/account-deletion` is accepted
  only when `auth_time` is at most 5 minutes old; otherwise it answers `BR-SET-008` and deletes nothing.
- **Pros:** no password reaches the backend; the same rule serves both sign-in methods.
- **Cons:** a deletion started more than 5 minutes after signing in again asks to sign in again.

### Option 2 — The backend checks the password with the identity provider's REST API

- **Cons:** the password passes through the backend; impossible for Google users.

## Decision

Option 1, accepted by the product owner on 2026-12-08.

## Consequences

- **Positive:** deletions need a fresh proof of identity without handling passwords.
- **Negative / trade-offs:** the 5-minute limit is a constant of the backend (`RecentSignIn.MAX_AGE`).
