# ADR-0010 — Authentication and identity

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Registration with email and password, email verification, password recovery, email change, generic
errors, several sessions, and failed-login limiting (FR-AUT-001 to FR-AUT-013, NFR-SEC-002, NFR-SEC-003).

## Decision drivers

- Security of credentials handled by a specialist service versus full control.
- Cost; integration with push (Firebase Cloud Messaging is the Android push channel).

## Options considered

### Option 1 — Firebase Authentication (email and password)

Offers email/password sign-up, email verification, password recovery, customizable email templates and
email enumeration protection (on by default for new projects). Email, social and anonymous sign-ins are
free up to 50,000 monthly active users. The backend verifies Firebase ID tokens; profile, username and
preferences live in the app's own database.

- **Pros:** proven security, nothing to store about passwords, quick to integrate; same console as push.
- **Cons:** vendor dependency; registration fields beyond email/password (names, country, currency) are sent to the backend after sign-up.

### Option 2 — Own authentication in the backend (Spring Security)

- **Pros:** full control of every message and rule.
- **Cons:** password storage, token rotation, verification and recovery flows, and abuse protection are the team's responsibility.

### Option 3 — Another managed identity service (for example Supabase Auth, Auth0)

- **Pros:** similar to Option 1.
- **Cons:** no advantage without the rest of that platform.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1, with email enumeration protection on, the sign-up quota per IP enabled, verification and
recovery emails customized in English and Spanish, and registration completed by a backend call that
creates the profile (names, country, local currency, username).

## Consequences

- **Positive:** less security-critical code.
- **Negative / trade-offs:** migrating away later requires a password reset campaign or a hash export.
- **Follow-up work:** failed-login limiting configuration (NFR-SEC-003).

## Implementation notes

- Sign in with Google (FR-AUT-015, DEC-079) uses the Google provider of Firebase Authentication: the app
  obtains a Google ID token with the Android Credential Manager and exchanges it for a Firebase session.
  The backend sees the same Firebase ID tokens as for password accounts.
- One account per email (BR-AUT-013) is the Firebase project setting "one account per email address";
  Google is a trusted provider for its own addresses, so signing in with Google links to an existing
  password account of that email and marks it verified.
- Registration is completed by `POST /v1/profile` for both ways to sign in. An email from a Google
  sign-in is taken as verified (BR-AUT-014); a password account must have verified its email first.
- Deleting the profile of an account that only uses Google re-authenticates with Google (BR-AUT-016).
- The app's Firebase configuration (`google-services.json`) and the service account key of the backend
  stay outside the repositories.
- The backend logs at start-up which token verifier it uses (firebase or fake), without credentials. The
  fake verifier, which trusts a request header, starts only with the profile `local`; configured under
  any other profiles, the service does not start.

## References

- https://firebase.google.com/docs/auth
- https://docs.cloud.google.com/identity-platform/docs/admin/email-enumeration-protection
