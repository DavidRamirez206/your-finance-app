# AUT — Authentication & user profile

> Requirements catalog for the authentication and user profile domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Registration, email verification, login, password recovery, sessions, username and the profile data
(name, email, country, profile icon, language). Appearance and privacy settings are in SET; the local
currency is in CUR.

## Functional requirements

### FR-AUT-001 — Register

- **Statement:** The user can register with first name, last name, email, password, password confirmation, country and local currency.
- **Source:** SRC L444, L88; DEC-008
- **Status:** confirmed
- **Rules:** BR-AUT-001, BR-AUT-002, BR-AUT-003, BR-AUT-004
- **Screen notes:** UI-AUT-001
- **Depends on:** FR-CUR-001

### FR-AUT-002 — Require email verification

- **Statement:** After registration the system shall send a verification email, tell the user to also check the spam folder, and keep the account unable to log in until the email is verified.
- **Source:** SRC L446
- **Status:** confirmed
- **Rules:** BR-AUT-006
- **Screen notes:** UI-AUT-002

### FR-AUT-003 — Resend the verification email

- **Statement:** The user can request a new verification email for an unverified account.
- **Source:** SRC L446
- **Status:** confirmed
- **Rules:** BR-AUT-005

### FR-AUT-004 — Log in

- **Statement:** The user can log in with email and password, only if the email is verified.
- **Source:** SRC L446
- **Status:** confirmed
- **Rules:** BR-AUT-006
- **Screen notes:** UI-AUT-001

### FR-AUT-005 — Recover the password

- **Statement:** The user can reset a forgotten password through a link sent to the registered email.
- **Source:** SRC L446
- **Status:** assumed
- **Assumption:** Recovery uses a single-use email link valid for 60 minutes; the new password follows BR-AUT-004.
- **Rules:** BR-AUT-004

### FR-AUT-006 — Log out

- **Statement:** The user can log out of the current device.
- **Source:** SRC L277
- **Status:** confirmed

### FR-AUT-007 — Generate a username

- **Statement:** The system shall generate a unique username for every new user at registration.
- **Source:** SRC L273
- **Status:** confirmed
- **Rules:** BR-AUT-007

### FR-AUT-008 — Edit name and username

- **Statement:** The user can edit first name, last name and username; a new username is accepted only if it is available.
- **Source:** SRC L273
- **Status:** confirmed
- **Rules:** BR-AUT-002, BR-AUT-007

### FR-AUT-009 — Change the email

- **Statement:** The user can change the registered email; the new address takes effect only after it is verified.
- **Source:** SRC L274
- **Status:** confirmed
- **Rules:** BR-AUT-009

### FR-AUT-010 — Choose a profile icon

- **Statement:** The user can choose a profile icon from a set provided by the app; it is shown with the user's name when the user has no profile photo (FR-AUT-014).
- **Source:** SRC L180, L275; DEC-061
- **Status:** confirmed
- **Screen notes:** UI-XCT-003

### FR-AUT-011 — Choose the language

- **Statement:** The user can choose English or Spanish, both before logging in and from the profile. On first launch the app is in English.
- **Source:** SRC L276, L448
- **Status:** confirmed
- **Rules:** BR-AUT-010
- **Screen notes:** UI-AUT-001
- **Depends on:** FR-XCT-009

### FR-AUT-012 — Edit the country

- **Statement:** The user can change the country chosen at registration.
- **Source:** DEC-008
- **Status:** assumed
- **Assumption:** The country is profile data like the name; changing it changes defaults only (for example the default number format, BR-SET-003), never existing data.

### FR-AUT-013 — Use several devices at once

- **Statement:** The user can be signed in on several devices at the same time; the server holds the authoritative data.
- **Source:** DEC-045
- **Status:** confirmed
- **Rules:** BR-XCT-008

### FR-AUT-014 — Profile photo

- **Statement:** The user can set a photo from the camera or the gallery as profile picture, replace it, or remove it to go back to the profile icon.
- **Source:** DEC-061, DEC-100
- **Status:** assumed
- **Assumption:** Formats, sizes and who sees the photo are team proposals (BR-AUT-011).
- **Rules:** BR-AUT-011, BR-XCT-009

### FR-AUT-015 — Sign in with Google

- **Statement:** The user can sign in with their Google account; the first time, the system creates the user's account after asking for country and local currency.
- **Source:** DEC-079
- **Status:** confirmed
- **Rules:** BR-AUT-012, BR-AUT-013, BR-AUT-014, BR-AUT-015, BR-AUT-016
- **Depends on:** FR-AUT-007, FR-CUR-001

### FR-AUT-016 — Close a session that is no longer valid

- **Statement:** The system shall close the session on the device when it is no longer valid, tell the user with the number of changes waiting to be uploaded, and keep those changes until someone logs in.
- **Source:** DEC-274
- **Status:** confirmed
- **Rules:** BR-AUT-017
- **Screen notes:** UI-AUT-001
- **Depends on:** FR-AUT-004, FR-XCT-006

### FR-AUT-017 — Bring the user's data to a device

- **Statement:** The first time a user logs in on a device that does not have their data, the system shall download all of it before showing any of it, tell the user how much has arrived, from 0 to 100 %, and, while the server does not answer, let the user go on with what has arrived.
- **Source:** DEC-322
- **Status:** confirmed
- **Screen notes:** UI-AUT-004
- **Depends on:** FR-AUT-004, FR-AUT-015

## Business rules

### BR-AUT-001 — Required registration data

- **Rule:** First name, last name, email, password, password confirmation, country and local currency are all required. The email must have a valid format and must not belong to another user (comparison ignores letter case).
- **On violation:** Registration is rejected and each invalid field is indicated.
- **Source:** SRC L444; DEC-008
- **Status:** confirmed
- **Applies to:** FR-AUT-001

### BR-AUT-002 — Profile field lengths

- **Rule:** First name 1–50 characters; last name 1–50 characters; email up to 254 characters. Spaces count.
- **On violation:** The value is rejected.
- **Source:** SRC L444; DEC-023, DEC-034
- **Status:** assumed
- **Assumption:** The source requires limits but gives none for these fields; values follow common practice.
- **Applies to:** FR-AUT-001, FR-AUT-008

### BR-AUT-003 — Password confirmation

- **Rule:** At registration the password must be entered twice and both entries must match.
- **On violation:** Registration is rejected.
- **Source:** SRC L444
- **Status:** confirmed
- **Applies to:** FR-AUT-001

### BR-AUT-004 — Password policy

- **Rule:** Passwords have at least 8 characters and contain at least one digit. The app's registration also limits them to 64 characters; the identity provider's recovery page applies its own maximum.
- **On violation:** The password is rejected with the policy shown.
- **Source:** SRC L444; DEC-102
- **Status:** confirmed
- **Applies to:** FR-AUT-001, FR-AUT-005

### BR-AUT-005 — Verification email resend limits

- **Rule:** A verification email can be resent at most once every 60 seconds and 5 times per hour, counted on each device (DEC-097).
- **On violation:** The request is refused, showing when it can be retried.
- **Source:** SRC L446; DEC-097
- **Status:** confirmed
- **Applies to:** FR-AUT-003

### BR-AUT-006 — Login conditions and error message

- **Rule:** Login succeeds only with a matching email and password and a verified email. Wrong credentials produce the same message whether the email or the password is wrong. Correct credentials on an unverified account produce a message to verify the email, with the option to resend it.
- **On violation:** Access is denied.
- **Source:** SRC L446
- **Status:** confirmed
- **Applies to:** FR-AUT-002, FR-AUT-004

### BR-AUT-007 — Username format and uniqueness

- **Rule:** A username is unique among all users (comparison ignores letter case), has 3–30 characters, and uses only lowercase letters, digits, dots and underscores. The generated username follows the same rules.
- **On violation:** The new username is rejected and the current one is kept.
- **Source:** SRC L273
- **Status:** assumed
- **Assumption:** Uniqueness and availability come from the source; the format is a team proposal.
- **Applies to:** FR-AUT-007, FR-AUT-008

### BR-AUT-008 — Usernames only link users

- **Rule:** Users find each other only through the user search (BR-SOC-001), which shows public profile fields only (BR-SOC-002). Linking users (counterparties, shared things) is done by choosing among one's friends, never by typing a username. Nothing else lists or suggests users.
- **On violation:** —
- **Source:** DEC-027, DEC-108
- **Status:** confirmed
- **Notes:** Until DEC-108, linking required the exact username and no user was ever listed.
- **Applies to:** FR-CPT-005, FR-SHP-007, FR-GRP-002

### BR-AUT-009 — Email change verification

- **Rule:** A new email must be verified like the registration email. Until then the current email stays in use for login and notifications. The new email must not belong to another user. Verifying it ends every session of the user, and the user is warned of this before confirming the change (DEC-103).
- **On violation:** The change is not applied.
- **Source:** SRC L274; DEC-103
- **Status:** confirmed
- **Applies to:** FR-AUT-009

### BR-AUT-010 — Stored preferences and defaults

- **Rule:** Theme, appearance mode (light, dark or automatic), hide amounts and language are stored in the user profile and restored at every login on any device. Without a session the app uses the defaults: neutral theme, automatic appearance, hide amounts off and English, unless a language was chosen on the device before logging in. That language becomes the language of the profile created at registration.
- **On violation:** —
- **Source:** SRC L448; DEC-009, DEC-064, DEC-127
- **Status:** confirmed
- **Applies to:** FR-AUT-011, FR-SET-001, FR-SET-002, FR-SET-003

### BR-AUT-011 — One profile photo per user

- **Rule:** A user has at most one profile photo. A new photo replaces the previous one, which is no longer kept. The photo is shown to the user on every device and to other users in the public profile (BR-SOC-002), search results and shared things, except to users either way blocked (DEC-108). Removing the photo, or deleting the profile, deletes it.
  - **Source image:** JPEG, PNG, WebP or HEIC, up to 10 MB and up to 200,000,000 pixels. What the file is comes from its content (its first bytes; for HEIC the brands of its `ftyp` box; for WebP also a RIFF length equal to the file's size), never from the type or extension the picker gives (DEC-134). AVIF, GIF and anything that is not an image (a script, an SVG, an HTML page) are refused. HEIC is accepted on Android 9 or later (DEC-099); on older phones it is refused with a message of its own.
  - **Processing on the device:** the pixel size is read from the header before decoding, and an image over the pixel limit is refused without decoding it; the image is decoded reduced and converted to sRGB; the orientation in its EXIF data is applied; the square the user chose (DEC-100) is cropped and reduced to 512 × 512; an animated image gives its first frame; transparency is kept. It is encoded as WebP, lowering the quality in steps (90, 75, 60, 45, 30) until it weighs at most 1 MB.
  - **Privacy:** the stored photo carries no EXIF or XMP data: no location, phone model or date leaves the device.
  - **Server:** accepts only a still WebP of 512 × 512 pixels and at most 1 MB, read from its header and chunks without decoding it: the RIFF length covers the whole file and its chunks fill it exactly (nothing appended), no animation, no EXIF or XMP. Any other declared type is refused before it is read.
  - **Access:** photos are kept in a private store and served only through links signed for 5 minutes to a signed-in user who may see that profile; the server refuses uploads if the store is public. Every upload increments the photo's version, which every device receives; anything that keeps a copy of the photo uses the version in its key, so an old photo is never shown for a new one.
- **On violation:** The photo is refused with a message that says why: not an image, format not accepted, format not supported on this phone, too heavy, too many pixels, or could not be made light enough.
- **Source:** DEC-061, DEC-099, DEC-108, DEC-132, DEC-134
- **Status:** assumed
- **Assumption:** One photo per user and replacement are decided (DEC-061); formats, size, resolution and who sees it are team proposals.
- **Applies to:** FR-AUT-014

### BR-AUT-012 — First sign-in with Google

- **Rule:** The first sign-in with a Google account whose email belongs to no user creates the account. First name, last name and email come from Google; country and local currency are required from the user; there is no password. The username is generated by BR-AUT-007. Until country and local currency are given, the account does not exist and nothing else can be used.
- **On violation:** The account is not created and the missing data is indicated.
- **Source:** DEC-079
- **Status:** confirmed
- **Applies to:** FR-AUT-015

### BR-AUT-013 — One account per email

- **Rule:** When a Google sign-in uses an email that already belongs to a user (comparison ignores letter case), the Google account is linked to that user: the user keeps one account and its data, and can sign in with the password or with Google. When that email was never verified, the identity provider removes the password: the user signs in only with Google from then on and is told so at that moment (DEC-101).
- **On violation:** —
- **Source:** DEC-079, DEC-101
- **Status:** confirmed
- **Applies to:** FR-AUT-015

### BR-AUT-014 — Google emails are verified

- **Rule:** An email provided by Google counts as verified; no verification email is sent and BR-AUT-006's verification condition is met.
- **On violation:** —
- **Source:** DEC-079
- **Status:** confirmed
- **Applies to:** FR-AUT-015, FR-AUT-002

### BR-AUT-015 — No password recovery for Google-only accounts

- **Rule:** Password recovery (FR-AUT-005) applies only to accounts that have a password. An account that only uses Google has none to recover.
- **On violation:** No recovery email is sent; the answer shown is the same as for any other email (BR-AUT-006).
- **Source:** DEC-079, DEC-098
- **Status:** confirmed
- **Applies to:** FR-AUT-005, FR-AUT-015

### BR-AUT-016 — Re-authentication with Google before deleting the profile

- **Rule:** Where deleting the profile asks for the password again (BR-SET-008), an account that only uses Google authenticates with Google again instead, with the same Google account.
- **On violation:** The profile is not deleted.
- **Source:** DEC-079
- **Status:** confirmed
- **Applies to:** FR-AUT-015, FR-SET-010

### BR-AUT-017 — Whose waiting changes they are

- **Rule:** The changes and data left on a device by a session that ended belong to the user of that session. The same user logging in keeps them, and the changes are uploaded in their order (BR-XCT-005). Another user logging in discards them all before anything of theirs is shown, sent or downloaded. Until then nothing is sent or downloaded with any session. Lacking a connection never ends a session.
- **On violation:** If the previous data cannot be removed, the other user does not log in and is told why.
- **Source:** DEC-274
- **Status:** confirmed
- **Applies to:** FR-AUT-016, FR-AUT-004, FR-AUT-015, FR-XCT-006

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L446 | Wrong credentials must not reveal whether the email or the password failed. | security |
| SRC L446 | Login only with a verified email; verification can be resent. | security |
| SRC L444 | Every input is validated and limited in length. | security |
| SRC L448 | Switching language must not crash the app. | reliability |
| DEC-023 | Limit failed login attempts (team proposal; not requested by the client). | security |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-CUR-001 | Currencies | The local currency is chosen at registration. |
| FR-XCT-009 | Cross-cutting | Both languages are available everywhere. |
| BR-XCT-008 | Cross-cutting | Server authority when several devices are used. |
