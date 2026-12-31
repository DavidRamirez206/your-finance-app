# AUT — Authentication & user profile: specification

> Detailed specification of the authentication and user profile domain.
> Requirements: `../01-elicitation/domains/aut-authentication.md`.

## 1. Overview

Registration with email verification, login, password recovery, sessions on several devices, and the
profile: names, username, email, country, profile icon or photo, language and stored preferences.

Depends on: CUR (local currency), XCT (connectivity rules). Used by: every domain.

## 2. Entities

### User

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| firstName / lastName | Names | text | yes | 1–50 each (BR-AUT-002) | — | user |
| email | Login email | text | yes | valid, ≤ 254, unique ignoring case (BR-AUT-001) | — | user |
| pendingEmail | New email awaiting verification | text | no | BR-AUT-009 | none | user |
| emailVerified | Verified | boolean | yes | — | false | system |
| passwordHash | Password, never stored in clear | secret | no for accounts that only use Google (BR-AUT-012) | BR-AUT-004 | — | user |
| signInMethods | Ways to sign in | set of {password, google} | yes | at least one (BR-AUT-013) | — | system |
| username | Handle | text | yes | 3–30, [a-z0-9._], unique ignoring case (BR-AUT-007) | generated | system / user |
| country | Country | country code | yes | — | — | user |
| profileIcon | Icon | text | yes | app set | first icon | user |
| profilePhoto | Photo shown instead of the icon | image | no | at most one, 512 × 512 (BR-AUT-011) | none | user |
| preferences | language, theme, appearance mode, hide amounts, home layout, number format, month start day | structure | yes | BR-AUT-010 | defaults | user |

### Session

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| user | User | reference | yes | — | — | system |
| device | Device | text | yes | several per user (FR-AUT-013) | — | system |
| createdAt | Start | datetime | yes | — | — | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Unverified: registered
    Unverified --> Verified: verification link used
    Verified --> Verified: email change verified
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| — | Unverified | registration confirmed | BR-AUT-001 to BR-AUT-004 | verification email sent |
| Unverified | Verified | valid link | link not expired (DEC-097) | login allowed |
| — | Verified | first sign-in with Google completed | BR-AUT-012 | account created without a verification email (BR-AUT-014) |
| Unverified | Verified | sign-in with Google using the same email | BR-AUT-013 | accounts linked |

## 4. Domain invariants

- BR-AUT-006 — Only verified users log in; wrong credentials never reveal which part failed.
- BR-AUT-007 — Usernames unique.
- BR-AUT-008 — Usernames only link users.
- BR-AUT-013 — One account per email, whatever the ways to sign in.
- BR-AUT-017 — The changes of one user are never uploaded with the session of another.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| UserRegistered | registration | CAT (default catalog), HOM (default layout), CUR (default currencies) |

## 6. Permissions

A user sees and edits only their own profile.

## 7. Functional requirements

### FR-AUT-001 — Register

**Description:** Names, email, password twice, country and local currency.

**Actor:** visitor · **Trigger:** registration

**Preconditions**
- Connectivity (BR-XCT-009).

**Main flow**
1. The visitor fills the data; the system validates (BR-AUT-001, BR-AUT-002, BR-AUT-003, BR-AUT-004).
2. The system creates the user, generates the username (FR-AUT-007) and sends the verification email (FR-AUT-002).

**Alternative and error flows**
- **A1 — Email already registered** (BR-AUT-001): rejected with a message that does not reveal more than necessary ("this email cannot be used").

**Postconditions**
- The user is unverified.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| firstName, lastName | text | yes | 1–50 | — | BR-AUT-002 |
| email | text | yes | valid, ≤ 254, unique | — | BR-AUT-001 |
| password, confirmation | secret | yes | 8–64, at least one digit; equal | — | BR-AUT-003, BR-AUT-004 |
| country, localCurrency | codes | yes | — | — | BR-AUT-001 |

**Acceptance criteria**

- **AC-AUT-001-01 — Register (BR-AUT-001)**
  Given no user with "ana@example.com"
  When Ana registers with all fields valid
  Then she is unverified and a verification email is sent
- **AC-AUT-001-02 — Country required (BR-AUT-001)**
  Given a registration without country
  When it is submitted
  Then it is rejected
- **AC-AUT-001-03 — Name length (BR-AUT-002)**
  Given a first name of 51 characters
  When it is submitted
  Then it is rejected
- **AC-AUT-001-04 — Passwords differ (BR-AUT-003)**
  Given password "Secret123" and confirmation "Secret124"
  When it is submitted
  Then it is rejected
- **AC-AUT-001-05 — Weak password (BR-AUT-004)**
  Given password "abcdefgh"
  When it is submitted
  Then it is rejected for missing a digit; "abcdefg1" and "12345678" are accepted (DEC-102)

**Edge cases**
- Emails differing only in letter case are the same email.

**Assumptions**
- Length limits and password policy are team proposals.

**Traceability:** FR-AUT-001 · BR-AUT-001, BR-AUT-002, BR-AUT-003, BR-AUT-004 · DEC-008, DEC-102 · SRC L444

### FR-AUT-002 — Require email verification

**Description:** The account cannot log in until its email is verified.

**Actor:** system · **Trigger:** registration

**Preconditions**
- None.

**Main flow**
1. The system sends an email with a single-use link, valid for as long as the identity service sets (DEC-097), and tells the user to also check spam.
2. Using the link verifies the email.

**Alternative and error flows**
- **A1 — Expired link**: the user is offered a new email (FR-AUT-003).

**Postconditions**
- Verified users can log in (BR-AUT-006).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| link | token | yes | single use, validity of the identity service | — | BR-AUT-006 |

**Acceptance criteria**

- **AC-AUT-002-01 — Login blocked until verified (BR-AUT-006)**
  Given Ana registered and not verified
  When she logs in with correct credentials
  Then access is denied with a message to verify the email and an option to resend it
- **AC-AUT-002-02 — Verified (BR-AUT-006)**
  Given Ana uses the link while it is valid
  When she logs in
  Then access is granted

**Edge cases**
- A used link cannot be used again.

**Assumptions**
- The validity is the identity service's (DEC-097).

**Traceability:** FR-AUT-002 · BR-AUT-006 · DEC-097 · SRC L446

### FR-AUT-003 — Resend the verification email

**Description:** Another verification email can be requested, with limits.

**Actor:** user · **Trigger:** resend

**Preconditions**
- The account is unverified.

**Main flow**
1. The system checks BR-AUT-005, sends a new link and invalidates previous ones.

**Alternative and error flows**
- **A1 — Too soon** (BR-AUT-005): refused, showing when it can be retried.

**Postconditions**
- Only the newest link works.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-AUT-005 |

**Acceptance criteria**

- **AC-AUT-003-01 — 60 seconds (BR-AUT-005)**
  Given a resend at 10:00:00
  When another is requested at 10:00:30
  Then it is refused, saying it can be retried at 10:01:00
- **AC-AUT-003-02 — Five per hour (BR-AUT-005)**
  Given 5 resends between 10:00 and 10:50
  When a sixth is requested at 10:55
  Then it is refused

**Edge cases**
- None.

**Traceability:** FR-AUT-003 · BR-AUT-005 · SRC L446

### FR-AUT-004 — Log in

**Description:** Email and password; generic error on failure.

**Actor:** user · **Trigger:** login

**Preconditions**
- Connectivity.

**Main flow**
1. The user enters email and password; the system checks them and the verification (BR-AUT-006).
2. A session is created for the device; pending preferences are restored (BR-AUT-010).

**Alternative and error flows**
- **A1 — Wrong credentials** (BR-AUT-006): the same message for wrong email or wrong password.

**Postconditions**
- The user's data is downloaded to the device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| email, password | text | yes | — | — | BR-AUT-006 |

**Acceptance criteria**

- **AC-AUT-004-01 — Same message (BR-AUT-006)**
  Given a registered "ana@example.com"
  When someone logs in with "ana@example.com" and a wrong password, and then with "nobody@example.com"
  Then both attempts show exactly the same message
- **AC-AUT-004-02 — Success (BR-AUT-006)**
  Given Ana verified
  When she logs in with correct credentials
  Then she reaches her home

**Edge cases**
- None.

**Traceability:** FR-AUT-004 · BR-AUT-006 · SRC L446

### FR-AUT-005 — Recover the password

**Description:** Reset through an emailed single-use link.

**Actor:** user · **Trigger:** "forgot password"

**Preconditions**
- Connectivity.

**Main flow**
1. The user enters an email; the system always answers that, if the email exists, a link was sent.
2. The link (single use, 60 minutes) lets the user set a new password (BR-AUT-004); every session ends.

**Alternative and error flows**
- **A1 — Expired link**: a new request is needed.

**Postconditions**
- The old password no longer works.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| newPassword | secret | yes | BR-AUT-004 | — | BR-AUT-004 |

**Acceptance criteria**

- **AC-AUT-005-01 — Reset (BR-AUT-004)**
  Given Ana requests recovery and uses the link within 60 minutes
  When she sets "NewPass2026"
  Then she can log in with it and not with the old password
- **AC-AUT-005-02 — Policy applies (BR-AUT-004)**
  Given the recovery link
  When she sets "short1"
  Then it is rejected
- **AC-AUT-005-03 — No disclosure**
  Given "nobody@example.com" is not registered
  When recovery is requested for it
  Then the same answer is shown as for a registered email

**Edge cases**
- Ending every session signs out every device; their pending changes stay queued until login (FR-AUT-016).

**Assumptions**
- The link mechanism and validity are team proposals.

**Traceability:** FR-AUT-005 · BR-AUT-004 · SRC L446

### FR-AUT-006 — Log out

**Description:** Ends the session on the current device.

**Actor:** user · **Trigger:** log out

**Preconditions**
- None.

**Main flow**
1. If changes are pending upload, the system warns and asks to confirm.
2. The session ends; the device returns to the login with default appearance.

**Alternative and error flows**
- None.

**Postconditions**
- Other devices stay signed in.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-AUT-006-01 — Other devices unaffected**
  Given Ana signed in on two phones
  When she logs out on one
  Then the other stays signed in
- **AC-AUT-006-03 — Nothing of the account stays on the device (DEC-159)**
  Given Ana, with data, a PIN lock, a registration kept for her email, notifications shown and pushes registered on a phone
  When she logs out there and Luis signs in on it
  Then the server no longer sends Ana's pushes to that phone, every local table is empty but for the language the app is read in (DEC-222) and the database file compacted, the lock, the kept registration, the notifications shown and the state in memory are gone, and Luis sees only his own data
- **AC-AUT-006-02 — Pending warning**
  Given 2 pending changes
  When she logs out
  Then she is warned they will be lost and must confirm

**Edge cases**
- None.

**Traceability:** FR-AUT-006 · SRC L277

### FR-AUT-007 — Generate a username

**Description:** Unique username at registration.

**Actor:** system · **Trigger:** registration

**Preconditions**
- None.

**Main flow**
1. The system derives a candidate from the names (lowercase, accents removed, dot between names) and appends digits until unique (BR-AUT-007).

**Alternative and error flows**
- None.

**Postconditions**
- The username follows BR-AUT-007.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-AUT-007 |

**Acceptance criteria**

- **AC-AUT-007-01 — Derived (BR-AUT-007)**
  Given no user "ana.perez"
  When Ana Pérez registers
  Then her username is "ana.perez"
- **AC-AUT-007-02 — Unique (BR-AUT-007)**
  Given "ana.perez" taken
  When another Ana Pérez registers
  Then her username is "ana.perez" followed by digits, for example "ana.perez2"

**Edge cases**
- Long names are cut so the username has at most 30 characters.

**Assumptions**
- The derivation is a team proposal.

**Traceability:** FR-AUT-007 · BR-AUT-007 · SRC L273

### FR-AUT-008 — Edit name and username

**Description:** Names and an available username can be changed.

**Actor:** user · **Trigger:** profile edit

**Preconditions**
- Username changes need connectivity.

**Main flow**
1. The user edits; the system validates (BR-AUT-002, BR-AUT-007), asks to confirm and saves.

**Alternative and error flows**
- **A1 — Username taken** (BR-AUT-007): rejected; the current one stays.

**Postconditions**
- Links made by others to this user remain (they are by user, not by text).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| firstName, lastName | text | yes | 1–50 | current | BR-AUT-002 |
| username | text | yes | 3–30, [a-z0-9._], available | current | BR-AUT-007 |

**Acceptance criteria**

- **AC-AUT-008-01 — Taken (BR-AUT-007)**
  Given "luis.g" taken
  When Ana changes her username to "Luis.G"
  Then it is rejected
- **AC-AUT-008-02 — Invalid characters (BR-AUT-007)**
  Given Ana
  When she enters "ana pérez"
  Then it is rejected
- **AC-AUT-008-03 — Name length (BR-AUT-002)**
  Given Ana
  When her last name is empty
  Then it is rejected

**Edge cases**
- None.

**Traceability:** FR-AUT-008 · BR-AUT-002, BR-AUT-007 · SRC L273

### FR-AUT-009 — Change the email

**Description:** The new email takes effect after verification.

**Actor:** user · **Trigger:** email change

**Preconditions**
- Connectivity.

**Main flow**
1. The user enters a new email; the system warns that verifying it will end the session on every device (DEC-103) and, once the user confirms, checks it is unused and sends a verification link to it (BR-AUT-009).
2. On verification, the new email replaces the old one; a security notice goes to the old address.

**Alternative and error flows**
- **A1 — Email in use** (BR-AUT-009): rejected.

**Postconditions**
- Until verified, the old email is used for login.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| newEmail | text | yes | valid, unique | — | BR-AUT-009 |

**Acceptance criteria**

- **AC-AUT-009-01 — Old email until verified (BR-AUT-009)**
  Given Ana changes to "ana.new@example.com" and has not verified it
  When she logs in with "ana@example.com"
  Then access is granted
- **AC-AUT-009-02 — Verified (BR-AUT-009)**
  Given she verifies the new email
  When she logs in with "ana@example.com"
  Then access is denied, and "ana.new@example.com" works
- **AC-AUT-009-03 — Warned before every session ends (BR-AUT-009)**
  Given Ana signed in on a phone and a tablet
  When she asks to change her email to "ana.new@example.com"
  Then before anything is sent she is told "When you confirm the new email, you will be signed out on all your devices." ("Cuando confirmes el correo nuevo, se cerrará tu sesión en todos tus dispositivos."); declining sends nothing

**Edge cases**
- None.

**Traceability:** FR-AUT-009 · BR-AUT-009 · DEC-103 · SRC L274

### FR-AUT-010 — Choose a profile icon

**Description:** An icon from the app's set, shown when the user has no profile photo.

**Actor:** user · **Trigger:** profile edit

**Preconditions**
- None.

**Main flow**
1. The user picks an icon; the system stores it.

**Alternative and error flows**
- None.

**Postconditions**
- Shown with the user's name in the navigation unless a profile photo is set (FR-AUT-014).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| profileIcon | text | yes | app set | first icon | — |

**Acceptance criteria**

- **AC-AUT-010-01 — Chosen icon shown**
  Given Ana picks the "fox" icon
  When she opens the navigation
  Then the fox icon is shown with her name

**Edge cases**
- None.

**Traceability:** FR-AUT-010 · SRC L180, L275

### FR-AUT-011 — Choose the language

**Description:** English or Spanish, before login and in the profile; stored and restored.

**Actor:** user · **Trigger:** language choice

**Preconditions**
- None.

**Main flow**
1. Before login the choice applies to the device; after login it is stored in the profile and restored on every login (BR-AUT-010).

**Alternative and error flows**
- None.

**Postconditions**
- The app is shown in that language (FR-XCT-009).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| language | enum | yes | English, Spanish | English | BR-AUT-010 |

**Acceptance criteria**

- **AC-AUT-011-01 — Restored at login (BR-AUT-010)**
  Given Ana chose Spanish in her profile
  When she logs in on a new device
  Then the app is in Spanish
- **AC-AUT-011-02 — Before login (BR-AUT-010)**
  Given a fresh installation
  When the visitor switches to Spanish on the login
  Then the login and registration are in Spanish

**Edge cases**
- A language chosen before login on a device is replaced by the profile's after login.

**Traceability:** FR-AUT-011 · BR-AUT-010 · SRC L276, L448

### FR-AUT-012 — Edit the country

**Description:** The country can change; it affects defaults only.

**Actor:** user · **Trigger:** profile edit

**Preconditions**
- None.

**Main flow**
1. The user picks a new country and confirms; the system stores it.

**Alternative and error flows**
- None.

**Postconditions**
- Existing data and chosen preferences are unchanged.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| country | code | yes | — | current | — |

**Acceptance criteria**

- **AC-AUT-012-01 — Preferences kept**
  Given Ana in Colombia with number format "1.234,56" chosen explicitly
  When she changes her country to Mexico
  Then her number format stays "1.234,56"

**Edge cases**
- None.

**Assumptions**
- The country only drives defaults (team proposal).

**Traceability:** FR-AUT-012 · DEC-008

### FR-AUT-013 — Use several devices at once

**Description:** Several simultaneous sessions; the server is the authority.

**Actor:** user · **Trigger:** logging in on another device

**Preconditions**
- None.

**Main flow**
1. A new session is created without ending others.
2. Changes from every device go through the server, which re-validates them (BR-XCT-008).

**Alternative and error flows**
- **A1 — Conflict** (BR-XCT-008): the later upload fails and goes to failed-upload handling.

**Postconditions**
- Every device converges to the server's data.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-XCT-008 |

**Acceptance criteria**

- **AC-AUT-013-01 — Both devices see the change (BR-XCT-008)**
  Given Ana on two online phones
  When she records an expense on phone 1
  Then phone 2 shows it after its next refresh
- **AC-AUT-013-02 — Conflict (BR-XCT-008)**
  Given both phones offline and "Wallet" with an expense as its latest transaction
  When phone 1 deletes it and phone 2 records a newer expense in "Wallet", and phone 2 uploads first
  Then phone 1's deletion fails because the expense is no longer the latest

**Edge cases**
- None.

**Traceability:** FR-AUT-013 · BR-XCT-008 · DEC-045

### FR-AUT-014 — Profile photo

**Description:** A photo from the camera or the gallery replaces the profile icon; there is at most one per user.

**Actor:** user · **Trigger:** profile edit

**Preconditions**
- The user is logged in and has connectivity (BR-XCT-009).

**Main flow**
1. The user takes or picks a photo and, when it is larger than the circular frame, drags it to choose the part that shows in the circle (DEC-100).
2. The system reduces it to 512 × 512 pixels and stores it as the user's only profile photo, replacing any previous one (BR-AUT-011).
3. The photo is shown instead of the profile icon on every device of the user.

**Alternative and error flows**
- **A1 — Remove the photo:** after confirming, the photo is deleted and the profile icon is shown again.
- **A2 — Unsupported or too large image** (BR-AUT-011): rejected with an explanation.
- **A3 — No connectivity** (BR-XCT-009): the option is not offered, with an explanation.

**Postconditions**
- The user has zero or one profile photo stored.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| photo | image | no | JPEG, PNG, WebP or HEIC, ≤ 10 MB | none | BR-AUT-011 |

**Acceptance criteria**

- **AC-AUT-014-01 — Replace the photo (BR-AUT-011)**
  Given Ana has a profile photo of a beach
  When she sets a photo of a mountain
  Then only the mountain photo is stored and shown on her phone and her tablet
- **AC-AUT-014-02 — Remove the photo (BR-AUT-011)**
  Given Ana has a profile photo and the "fox" profile icon
  When she removes the photo and confirms
  Then no photo is stored and the fox icon is shown with her name
- **AC-AUT-014-03 — Too large (BR-AUT-011)**
  Given an image of 12 MB
  When Ana picks it as profile photo
  Then it is rejected with an explanation
- **AC-AUT-014-04 — Offline (BR-XCT-009)**
  Given Ana has no connectivity
  When she opens the profile
  Then setting or removing the photo is not offered, with an explanation
- **AC-AUT-014-05 — Seen by list members (BR-AUT-011)**
  Given Ana shares a shopping list with Luis and has a profile photo
  When Luis opens the list's members
  Then he sees Ana's photo next to her username
- **AC-AUT-014-06 — Public, except for blocked users (BR-AUT-011)**
  Given Ana has a profile photo, Marta is a stranger to her and Ana blocked Pedro
  When Marta and Pedro look for Ana's photo
  Then Marta sees it and Pedro does not
- **AC-AUT-014-07 — The content decides (BR-AUT-011)**
  Given an HTML page or an SVG renamed to ".jpg", and a PNG the picker calls JPEG
  When each is chosen as the photo
  Then the first two are refused as not being an image, and the PNG is accepted
- **AC-AUT-014-08 — HEIC and AVIF (BR-AUT-011)**
  Given a HEIC photo and an AVIF image
  When each is chosen on Android 9 or later, and the HEIC on Android 8
  Then the HEIC is accepted on Android 9, refused on Android 8 with the message that the format is not supported on that phone, and the AVIF is refused as a format not accepted
- **AC-AUT-014-09 — WebP with a false length (BR-AUT-011)**
  Given a WebP whose RIFF length is not its size, or with bytes after the picture
  When it is chosen on the device or sent to the server
  Then it is refused
- **AC-AUT-014-10 — Giant image (BR-AUT-011)**
  Given a file of less than 100 bytes that declares 30,000 × 30,000 pixels, and a photo of 16,320 × 12,240
  When each is chosen
  Then the first is refused without being decoded and the app keeps running; the second is accepted and decoded reduced
- **AC-AUT-014-11 — What the server stores (BR-AUT-011)**
  Given a WebP that is animated, or carries EXIF or XMP, or is not 512 × 512, sent without the app
  When the server receives it
  Then it is refused with its reason and nothing is stored
- **AC-AUT-014-12 — Private store and versioned copies (BR-AUT-011)**
  Given the photo store was made public
  When a photo is uploaded
  Then the upload is refused
  And given Ana replaces her photo twice, each copy kept on a device is keyed by a different version
- **AC-AUT-014-13 — Weight (BR-AUT-011)**
  Given a picture that does not compress
  When it is encoded
  Then the quality is lowered in steps until it weighs at most 1 MB, and if it cannot, the message says the photo could not be made light enough and nothing is sent
- **AC-AUT-014-14 — No location leaves the phone (BR-AUT-011)**
  Given a photo whose EXIF data has GPS coordinates and the phone model
  When it is set as the profile photo
  Then the file uploaded has no EXIF or XMP data
- **AC-AUT-014-15 — Upright (BR-AUT-011)**
  Given photos stored rotated 90°, 180° and 270° and one mirrored, each with its EXIF orientation
  When each is set as the profile photo
  Then the stored photo shows upright and unmirrored
- **AC-AUT-014-16 — Transparency (BR-AUT-011)**
  Given a PNG with transparent areas
  When it is set as the profile photo
  Then the stored photo keeps them transparent
- **AC-AUT-014-17 — Animations (BR-AUT-011)**
  Given an animated WebP or an animated PNG
  When it is set as the profile photo
  Then the stored photo is its first frame, still
- **AC-AUT-014-18 — Colors (BR-AUT-011)**
  Given a photo in Display P3
  When it is set as the profile photo
  Then the stored photo is in sRGB with its colors converted

**Edge cases**
- Deleting the profile deletes the photo (BR-SET-007); "delete all data" keeps it.

**Assumptions**
- Formats, the 10 MB limit, the 512 × 512 size and visibility to list members are team proposals.

**Traceability:** FR-AUT-014 · BR-AUT-011, BR-XCT-009 · DEC-061, DEC-100, DEC-108

### FR-AUT-015 — Sign in with Google

**Description:** The user signs in with a Google account. The first time, the account is created after the user gives country and local currency.

**Actor:** user · **Trigger:** sign-in with Google

**Preconditions**
- Connectivity.

**Main flow**
1. The user chooses to sign in with Google and picks a Google account; Google confirms the identity.
2. If a user with that email exists, the system links the Google account to it when it was not linked yet (BR-AUT-013) and starts the session.
3. Otherwise the system asks for country and local currency, with the names from Google proposed, and creates the account: verified (BR-AUT-014), without a password, with a generated username (BR-AUT-007, BR-AUT-012) and the default data of any new user.
4. A session is created for the device and the user's data is downloaded.

**Alternative and error flows**
- **A1 — Cancelled at Google**: nothing changes; the user stays signed out.
- **A2 — Country or local currency missing** (BR-AUT-012): the account is not created; the missing data is indicated.
- **A3 — First sign-in abandoned** (BR-AUT-012): no account exists; the next sign-in with Google asks for the data again.

**Postconditions**
- The user has exactly one account for that email and is signed in.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| Google account | identity confirmed by Google | yes | — | — | BR-AUT-014 |
| firstName, lastName | text | first time | 1–50 each | from Google | BR-AUT-002 |
| country | country code | first time | — | — | BR-AUT-012 |
| localCurrency | currency | first time | offered currencies | — | BR-AUT-012, FR-CUR-001 |

**Acceptance criteria**

- **AC-AUT-015-01 — First sign-in creates the account (BR-AUT-012)**
  Given nobody is registered with "ana@gmail.com"
  When Ana Pérez signs in with that Google account and gives country Colombia and local currency COP
  Then an account exists with email "ana@gmail.com", first name "Ana", last name "Pérez", username "ana.perez", country Colombia and local currency COP, and she is signed in
- **AC-AUT-015-02 — Country and local currency required (BR-AUT-012)**
  Given Ana signing in with Google for the first time
  When she confirms without a local currency
  Then no account is created and the local currency is indicated as missing
- **AC-AUT-015-03 — Existing email is linked, not duplicated (BR-AUT-013)**
  Given Ana registered with "ana@gmail.com" and a password, verified, with 3 accounts
  When she signs in with the Google account "Ana@Gmail.com"
  Then she reaches the same account with its 3 accounts, there is still one user with that email, and she can sign in with the password or with Google
- **AC-AUT-015-04 — Google email is verified (BR-AUT-014)**
  Given Ana's first sign-in with Google completed
  When she uses the app
  Then no verification email was sent and nothing asks her to verify her email
- **AC-AUT-015-05 — Linking verifies an unverified registration (BR-AUT-013, BR-AUT-014)**
  Given Ana registered with "ana@gmail.com" and a password and never verified the email
  When she signs in with the Google account "ana@gmail.com"
  Then her account is verified and she is signed in
- **AC-AUT-015-06 — No password recovery for a Google-only account (BR-AUT-015)**
  Given Ana's account only uses Google
  When someone asks to recover the password of "ana@gmail.com"
  Then no recovery email is sent and the message shown is the same as for any other email
- **AC-AUT-015-07 — Deleting the profile authenticates with Google again (BR-AUT-016)**
  Given Ana's account only uses Google
  When she asks to delete her profile
  Then she is asked to authenticate with Google again; with the same Google account the profile is deleted, and with another one or on cancelling it is not
- **AC-AUT-015-08 — Username collision (BR-AUT-007)**
  Given a user "ana.perez" exists
  When another Ana Pérez signs in with Google for the first time and completes the data
  Then her username is "ana.perez2"
- **AC-AUT-015-09 — Told that the password no longer works (BR-AUT-013)**
  Given Ana registered with "ana@gmail.com" and a password and never verified the email
  When she signs in with the Google account "ana@gmail.com"
  Then she is told "Your account now signs in with Google; the previous password no longer works." ("Tu cuenta ahora entra con Google; la contraseña anterior ya no sirve."), and signing in with the old password fails with the usual message

**Edge cases**
- A Google account without a family name: the last name is asked together with country and local currency (BR-AUT-002 requires it).
- A user created with Google can later set a password; from then on password recovery applies.
- Offline: sign-in with Google is not offered (BR-XCT-009).

**Assumptions**
- Proposing the names from Google and letting the user correct them before the account is created is a team proposal.

**Traceability:** FR-AUT-015 · BR-AUT-012 to BR-AUT-016, BR-AUT-007, BR-AUT-002 · DEC-079, DEC-101

### FR-AUT-016 — Close a session that is no longer valid

**Description:** A session can end without the user logging out of the device: the password was changed or recovered, the email was changed, or the account was disabled or deleted. The device returns to the login and the changes not uploaded yet wait for their user.

**Actor:** system · **Trigger:** the session is found no longer valid

**Preconditions**
- A user is signed in on the device.

**Main flow**
1. The session closes on the device; its data and its pending changes stay there, not shown.
2. The login tells that the session expired and, when there are pending changes, how many, and that logging in with another account discards them.
3. The same user logs in and finds their data; the pending changes are uploaded in their order (BR-AUT-017).

**Alternative and error flows**
- **A1 — Another user logs in** (BR-AUT-017): the data and the pending changes of the previous user are removed first; then the other user's data is downloaded.
- **A2 — The previous data cannot be removed** (BR-AUT-017): the other user does not log in and is told why.
- **A3 — No connection when the session has to be renewed**: the session stays open and the changes are retried later (BR-XCT-006).

**Postconditions**
- No change was uploaded with the session of a user who did not make it.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-AUT-017 |

**Acceptance criteria**

- **AC-AUT-016-01 — Closed, with the changes kept (BR-AUT-017)**
  Given Ana signed in on a phone with 2 changes not uploaded
  When her session is no longer valid
  Then the phone asks to log in and tells her about the 2 changes, no figure of hers is shown, also outside the app, and the changes are still there after closing the app
- **AC-AUT-016-02 — The same user continues (BR-AUT-017, BR-XCT-005)**
  Given Ana's session ended with changes waiting
  When she logs in again on that phone
  Then she finds her data as it was and the changes are uploaded in their order
- **AC-AUT-016-03 — Another user starts clean (BR-AUT-017)**
  Given Ana's session ended with changes waiting
  When Luis logs in on that phone
  Then Ana's changes and data are removed before he enters and he sees only his own; if they cannot be removed, he does not enter and is told why
- **AC-AUT-016-04 — Nothing crosses accounts (BR-AUT-017)**
  Given Ana's session ended with changes waiting
  When Luis's login has been accepted and Ana's data has not been removed yet
  Then nothing is uploaded or downloaded
- **AC-AUT-016-05 — Refused by the server (BR-AUT-017)**
  Given the server refuses the session of a call
  When the session can be renewed
  Then the call is sent once more with the renewed session; when it cannot, the session closes as in AC-AUT-016-01
- **AC-AUT-016-06 — Without a connection it does not end (BR-AUT-017)**
  Given Ana without a connection when her session has to be renewed
  When a change is uploaded
  Then it waits as for any lack of connection and she stays signed in

**Edge cases**
- The app lock stays on for the same user, who is asked for the PIN after logging in; for another user it is removed.
- The session ends before the user's data was downloaded: there is nothing to keep.

**Traceability:** FR-AUT-016 · BR-AUT-017, BR-XCT-005, BR-XCT-006 · DEC-274

### FR-AUT-017 — Bring the user's data to a device

**Description:** The first time an account is used on a device, its data is downloaded whole before any of it is shown, and the user is told how much has arrived.

**Actor:** system · **Trigger:** a user logs in on a device that does not have their data

**Preconditions**
- The login was accepted (FR-AUT-004, FR-AUT-015).

**Main flow**
1. The system asks the server for the data of the user and for how much there is in all.
2. The system tells the user how much has arrived, from 0 to 100 %, each time a part of it is stored on the device.
3. The rates of the user's currencies are brought too.
4. When everything is on the device, the system tells 100 % and shows the home.

**Alternative and error flows**
- **A1 — No answer:** the user is told and can go on with what has arrived; the rest is brought when the server answers again, from where it was left.
- **A2 — The app is closed meanwhile:** at the next start it goes on from where it was, with what had arrived.
- **A3 — The rates do not come:** the data is shown; amounts in other currencies wait for their rate (BR-CUR-008).

**Postconditions**
- The device has the data of the user. No later start of the app tells anything of a download, whatever changes it brings.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-AUT-017-01 — Whole before it is shown**
  Given Ana with 2,000 transactions, who logs in on a phone without her data
  When half of her data has arrived
  Then she is told 50 % and none of her figures is shown
- **AC-AUT-017-02 — From 0 to 100 %**
  Given the same login
  When all her data and her rates have arrived
  Then she is told 100 % and her home is shown with her figures
- **AC-AUT-017-03 — Only the first time**
  Given Ana's data already on her phone
  When she opens the app again, with new changes of another device to download
  Then her home is shown at once and nothing is told of the download
- **AC-AUT-017-04 — No answer**
  Given 40 % of Ana's data on the phone
  When the server stops answering
  Then she is told so and can go on with what has arrived, and what is missing comes when the server answers again
- **AC-AUT-017-05 — Closed in the middle**
  Given 40 % of Ana's data on the phone
  When the app is closed and opened again
  Then the download goes on from 40 % and what had arrived is not asked for again
- **AC-AUT-017-06 — Nothing is told of a part**
  Given Ana with an account under its minimum balance and a debt closed last month, both among what has arrived
  When the rest of her data is still arriving
  Then no reminder, alert nor celebration is raised
- **AC-AUT-017-07 — Told from the first part**
  Given Ana with 2,000 transactions who last changed her language to Spanish, and logs in on a phone in English
  When the first part of her data arrives
  Then she is told how much of it is there, in Spanish

**Edge cases**
- A user who has just registered downloads the default categories in the same way, in one part.
- A user who logs in again after their session ended finds the data on the device (FR-AUT-016): nothing is told.
- More data can be recorded on another device meanwhile: it is never told as more than 100 %.

**Traceability:** FR-AUT-017 · DEC-322
