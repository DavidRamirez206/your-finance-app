# ADR-0026 — Password recovery through the backend

- **Status:** accepted
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

Password recovery sends a single-use link by email (FR-AUT-005). An account that only uses Google has no
password and must not receive a recovery email (BR-AUT-015), while the answer must never reveal whether
an email is registered (AC-AUT-005-03). Firebase Authentication (ADR-0010) sends a recovery email to any
registered address when the app asks it directly.

## Decision drivers

- BR-AUT-015, FR-AUT-005, NFR-PRIV (no account enumeration), ADR-0010 (no own email service).

## Options considered

### Option 1 — A public backend endpoint that decides and asks Firebase to send

- `POST /v1/password-recovery` with the email, without a session. The backend looks the email up with
  the Firebase Admin SDK; only when that user has the password provider does it ask Firebase
  Authentication to send its recovery email (Identity Toolkit `accounts:sendOobCode`, `PASSWORD_RESET`).
- The answer is always `204`, whatever the email, so nothing is revealed.
- At most 5 requests per IP address per hour; more are answered `204` as well and send nothing.
- **Pros:** BR-AUT-015 holds; the emails and the link stay Firebase's; no email service of our own.
- **Cons:** one more public endpoint to protect.

### Option 2 — The app asks Firebase directly

- **Cons:** a Google-only account would receive the email and could create a password.

## Decision

Option 1, accepted by the product owner on 2026-12-08.

## Consequences

- **Positive:** recovery follows the rules without handling passwords in the backend.
- **Negative / trade-offs:** the backend needs the project's Web API key (`FIREBASE_WEB_API_KEY`, outside
  the repositories) to call Identity Toolkit.

## Implementation notes

- The limit of 5 requests per address and hour is counted in the memory of each backend instance: a
  restart resets it, and with several instances each counts its own. Accepted for the beta, which runs
  at most 2 instances (Cloud Run maximum); with more traffic the count moves to the database.
