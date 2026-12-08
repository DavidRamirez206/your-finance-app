# ADR-0020 — Data deletion and profile photo storage

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Users can delete all their data or their whole profile (FR-SET-009, FR-SET-010). Each user may have one
profile photo (FR-AUT-014, BR-AUT-011) that must be stored outside the database (ADR-0009).

## Decision drivers

- NFR-DATA-004, BR-SET-007, BR-SET-008, BR-AUT-011, ADR-0009 (zero cost).
- No storage keys inside the app.

## Options considered

### Option 1 — One server operation per deletion kind; profile photo in Supabase Storage through the backend

- **Delete all data:** one database transaction deletes the user's financial rows (soft-deleted rows included), restores default categories, keeps profile, profile photo and preferences, and bumps the change-feed cursor so devices clear their local data.
- **Delete profile:** the same, plus profile, devices and the profile photo; then the Firebase Authentication user is deleted; every session ends.
- **Backups:** deleted data disappears from backups when they expire (7 days during the beta); the privacy policy says so.
- **Profile photo:**
  - The app crops the photo to a square, resizes it to 512 × 512 and encodes it as WebP (about 50 KB) before uploading.
  - The app sends it to the backend (`PUT /v1/profile/photo`); the backend checks type and size and writes it to a private Supabase Storage bucket at the fixed path `profile-photos/{userId}.webp`, **overwriting** the previous file, so a user never has more than one photo.
  - The backend increments `profile_photo_version` on the user; devices see the change through the change feed and download the photo again.
  - Photos are read through short-lived signed links issued by the backend (`GET /v1/users/{id}/photo`), only to the owner and to members of shopping lists the owner shares (BR-AUT-011). Devices cache the photo.
  - Removing the photo (`DELETE /v1/profile/photo`) and deleting the profile delete the file.

- **Pros:** complete, auditable deletion; one photo per user by construction; zero cost; no Supabase credentials in the app.
- **Cons:** photo upload needs connectivity (BR-XCT-009).

### Option 2 — The app uploads directly to Supabase Storage

- **Cons:** the app needs storage credentials or signed upload links; type and size checks depend on bucket policies.

## Decision

Option 1, accepted by the product owner on 2026-12-07.

## Consequences

- **Positive:** deletion is simple and complete; storage use is bounded by the number of users.
- **Negative / trade-offs:** the backend handles photo bytes (small, infrequent).

## Implementation notes

- `PUT /v1/profile/photo` accepts only a WebP image of 512 × 512 pixels of at most 1 MB; anything else is
  rejected with BR-AUT-011. The 10 MB limit of BR-AUT-011 applies to the source image on the device.
- HEIC sources are decoded only on Android 9 or later (DEC-099).

- The backend reaches Storage with the project's secret API key (`sb_secret_…`, variable
  `YFA_SUPABASE_SECRET_KEY`), sent only in the `apikey` header. It is not a JWT: it is never decoded nor
  sent as `Authorization: Bearer`. Supabase retires its earlier JWT-based keys at the end of 2026, so
  none is used. The app holds no Supabase key.
- Signed links last 5 minutes and are created by the backend with the same key; reading through a
  signed link needs no key.
- **Amendment accepted on 2026-12-08 (DEC-116) (DEC-106, DEC-108):** the photo is also part of the public profile, so
  `GET /v1/users/{id}/photo` serves any signed-in user except one blocked either way. Deleting data or
  the profile hands shared things over instead of destroying them (ADR-0030).
