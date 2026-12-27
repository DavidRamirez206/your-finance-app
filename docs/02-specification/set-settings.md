# SET — Settings, security & privacy: specification

> Detailed specification of the settings, security and privacy domain.
> Requirements: `../01-elicitation/domains/set-settings.md`.

## 1. Overview

Appearance preferences (light, dark or automatic mode, theme, hide amounts), number format, month start day, app lock,
legal documents, the email opt-out, data deletion and the about information.

## 2. Entities

### Settings (part of the user's preferences)

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| appearanceMode | Appearance mode | enum | yes | light, dark, automatic (BR-SET-009) | automatic | user |
| theme | neutral or feminine | enum | yes | — | neutral | user |
| hideAmounts | Hide amounts | boolean | yes | — | false | user |
| numberFormat | "1,234.56" or "1.234,56" | enum | yes | BR-SET-003 | by country | user |
| monthStartDay | Start of calendar months | integer | yes | 1–31 (BR-SET-004) | 1 | user |
| emailOptOut | Optional emails off | boolean | yes | BR-SET-006 | false | user |

### App lock (per device)

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| enabled | Lock on | boolean | yes | — | false | user |
| pinHash | PIN, never stored in clear | secret | if enabled | 4–6 digits | — | user |
| biometrics | Fingerprint allowed | boolean | yes | device support | false | user |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Unlocked: app opened, lock off
    [*] --> Locked: app opened, lock on
    Locked --> Unlocked: PIN or fingerprint
    Unlocked --> Locked: 1 minute in background
```

## 4. Domain invariants

- BR-SET-001 — Appearance changes never lose data or position.
- BR-SET-008 — Deletions require connectivity, confirmation and password.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| MonthStartDayChanged | changed | TRX filters, BUD, STA recompute periods |

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-SET-001 — Light, dark or automatic appearance

**Description:** Light, dark or automatic (follows the device); automatic by default; applied immediately and stored.

**Actor:** user · **Trigger:** choosing the mode, or the device changing its mode while on automatic

**Preconditions**
- None.

**Main flow**
1. The user picks light, dark or automatic.
2. The app applies it immediately (BR-SET-001) and stores the choice in the profile (BR-AUT-010).
3. On automatic, whenever the device switches between light and dark, the app follows at once (BR-SET-009).

**Alternative and error flows**
- None.

**Postconditions**
- Restored at the next login.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| appearanceMode | enum | yes | light, dark, automatic | automatic | BR-SET-001, BR-SET-009, BR-AUT-010 |

**Acceptance criteria**

- **AC-SET-001-01 — Switch keeps data (BR-SET-001)**
  Given a half-filled expense
  When the user chooses dark mode
  Then the form keeps its data in dark mode
- **AC-SET-001-02 — Restored (BR-AUT-010)**
  Given dark mode chosen
  When the user logs in on another device
  Then dark mode is used there
- **AC-SET-001-03 — Default follows the device (BR-SET-009)**
  Given a new user whose phone is in dark mode
  When they first log in
  Then the appearance mode is automatic and the app is dark
- **AC-SET-001-04 — Device changes while the app is open (BR-SET-009)**
  Given automatic mode, the app in light mode and a half-filled expense
  When the phone switches to dark mode at sunset
  Then the app turns dark at once and the expense keeps its data
- **AC-SET-001-05 — Fixed choice ignores the device (BR-SET-009)**
  Given light mode chosen
  When the phone switches to dark mode
  Then the app stays light
- **AC-SET-001-06 — Turning the device keeps data (BR-SET-001)**
  Given an existing goal being edited, with its name changed and not saved
  When the device turns
  Then the form keeps the changed name, and leaving still asks before discarding it

**Edge cases**
- None.

**Traceability:** FR-SET-001 · BR-AUT-010, BR-SET-001, BR-SET-009 · DEC-064 · SRC L267

### FR-SET-002 — Feminine or neutral theme

**Description:** Neutral by default; feminine on request; stored.

**Actor:** user · **Trigger:** toggling

**Preconditions**
- None.

**Main flow**
1. The app switches immediately (BR-SET-001) and stores the choice (BR-AUT-010).

**Alternative and error flows**
- None.

**Postconditions**
- Without a session the app uses neutral.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| theme | enum | yes | neutral, feminine | neutral | BR-SET-001, BR-AUT-010 |

**Acceptance criteria**

- **AC-SET-002-01 — Default (BR-AUT-010)**
  Given a new user
  When they first log in
  Then the theme is neutral
- **AC-SET-002-02 — Logged out (BR-AUT-010)**
  Given a user with feminine theme
  When they log out
  Then the login is shown with the neutral theme
- **AC-SET-002-03 — Switch keeps position (BR-SET-001)**
  Given the user in the statistics area
  When they switch to feminine
  Then they remain in the statistics area

- **AC-SET-002-04 — Icons change with the theme (BR-XCT-015)**
  Given the neutral theme and the category "Groceries"
  When the user switches to the feminine theme
  Then "Groceries" and every other icon show their feminine version, and the stored icon of "Groceries" is unchanged

- **AC-SET-002-05 — Chart colors follow the theme (BR-SET-010)**
  Given expenses in 5 categories and the feminine theme
  When the user opens statistics by category
  Then the chart uses the first 5 pastel series colors in order, with a legend naming each category
- **AC-SET-002-06 — Color follows the category (BR-SET-010)**
  Given the chart of 5 categories where "Transport" has the third color
  When the user hides the first category with the filter
  Then "Transport" keeps the third color

**Edge cases**
- Combined with dark mode: both apply.

**Traceability:** FR-SET-002 · BR-AUT-010, BR-SET-001, BR-SET-010, BR-XCT-015 · DEC-009, DEC-063, DEC-065 · SRC L268

### FR-SET-003 — Hide amounts

**Description:** Masks every amount shown, including shared images and notifications.

**Actor:** user · **Trigger:** toggling

**Preconditions**
- None.

**Main flow**
1. The app masks amounts immediately (BR-SET-002), keeps position (BR-SET-001) and stores the choice (BR-AUT-010).

**Alternative and error flows**
- None.

**Postconditions**
- Amounts being typed by the user stay visible.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| hideAmounts | boolean | yes | — | false | BR-SET-002 |

**Acceptance criteria**

- **AC-SET-003-01 — Masked everywhere (BR-SET-002)**
  Given hide amounts on
  When the user opens the home, the history and a push about a budget
  Then no amount is visible in any of them
- **AC-SET-003-02 — Typing visible (BR-SET-002)**
  Given hide amounts on
  When the user types an expense amount
  Then the digits being typed are visible
- **AC-SET-003-03 — Restored (BR-AUT-010)**
  Given hide amounts on
  When the user logs in on another device
  Then amounts are hidden
- **AC-SET-003-04 — No crash, same position (BR-SET-001)**
  Given the user in the account detail
  When they toggle hide amounts twice
  Then they remain in the account detail

**Edge cases**
- None.

**Traceability:** FR-SET-003 · BR-AUT-010, BR-SET-001, BR-SET-002 · DEC-028 · SRC L269

### FR-SET-004 — Number format

**Description:** Thousands and decimal separators for input and display.

**Actor:** user · **Trigger:** choosing the format

**Preconditions**
- None.

**Main flow**
1. The user picks one of the two formats (BR-SET-003); display and parsing change immediately (BR-XCT-002).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| numberFormat | enum | yes | "1,234.56", "1.234,56" | country's | BR-SET-003, BR-XCT-002 |

**Acceptance criteria**

- **AC-SET-004-01 — Colombian default (BR-SET-003)**
  Given a user registered in Colombia
  When they see a balance of one million and a half
  Then it is shown as 1.500.000, and one of 1,500,000.50 as 1.500.000,50 (BR-XCT-023)
- **AC-SET-004-02 — Parsing follows (BR-XCT-002)**
  Given format "1,234.56"
  When the user types 1,500.5 as an amount
  Then the amount is 1,500.50

**Edge cases**
- Changing the format rewrites no stored data: amounts are stored as whole numbers of cents, never as formatted text, so every calculation is the same before and after the change. Amounts already typed are shown in the new format.
- Inbox entries written before the change keep the separators they were written with.

**Traceability:** FR-SET-004 · BR-SET-003, BR-XCT-002 · DEC-019, DEC-058 · SRC L427

### FR-SET-005 — Month start day

**Description:** The day each calendar month starts.

**Actor:** user · **Trigger:** choosing the day

**Preconditions**
- None.

**Main flow**
1. The user picks 1–31 (BR-SET-004); filters, monthly budgets and statistics use it from then on, for past periods too.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| monthStartDay | integer | yes | 1–31 | 1 | BR-SET-004 |

**Acceptance criteria**

- **AC-SET-005-01 — Period boundaries (BR-SET-004)**
  Given start day 25 and today 2026-03-10
  When "this month" is used
  Then it runs from 2026-02-25 to 2026-03-24
- **AC-SET-005-02 — Missing day (BR-SET-004)**
  Given start day 30 and today 2026-02-28
  When "this month" is used
  Then it runs from 2026-02-28 to 2026-03-29

**Edge cases**
- Changing the day mid-period recomputes the current monthly budget period.

**Traceability:** FR-SET-005 · BR-SET-004 · DEC-022 · SRC L428

### FR-SET-006 — App lock

**Description:** PIN or fingerprint to open the app.

**Actor:** user · **Trigger:** enabling the lock; opening the app

**Preconditions**
- None.

**Main flow**
1. The user sets a PIN twice and optionally allows fingerprint (BR-SET-005).
2. At start and after 1 minute in background, the app asks for PIN or fingerprint.

**Alternative and error flows**
- **A1 — Forgotten PIN** (BR-SET-005): the user signs in again with the same account, with the password or with Google, which disables the lock and offers to set a new PIN; or logs out.
- **A2 — Wrong PINs in a row** (BR-SET-012): after the fifth the next one waits 30 seconds; from the tenth on, 5 minutes.
- **A3 — PIN lost by the device** (BR-SET-011): as A1.

**Postconditions**
- The lock is per device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| pin | digits | yes | 4, entered twice | — | BR-SET-005 |
| biometrics | boolean | no | device support | false | BR-SET-005 |

**Acceptance criteria**

- **AC-SET-006-01 — PIN length (BR-SET-005)**
  Given a user enabling the lock
  When they enter "123"
  Then it is rejected, and so is "12345"; "1234" is accepted, and a PIN of 6 digits set before DEC-221 still opens the app
- **AC-SET-006-02 — Background timeout (BR-SET-005, DEC-170)**
  Given the lock on with the default time of 1 minute
  When the app stays 61 seconds in background and is reopened
  Then the PIN is requested; after 30 seconds it is not
- **AC-SET-006-05 — Time chosen (BR-SET-005, DEC-170)**
  Given the lock on
  When the user chose "immediately" and comes back after 1 second, or chose "5 minutes" and comes back after 301 seconds
  Then the PIN is requested; with "5 minutes" and 299 seconds it is not
- **AC-SET-006-03 — No fingerprint hardware (BR-SET-005)**
  Given a device without fingerprint support
  When the user enables the lock
  Then fingerprint is not offered
- **AC-SET-006-04 — Lock that can no longer be read (BR-SET-011)**
  Given the lock on and its stored PIN no longer readable on this device
  When the app starts
  Then it does not close, stays locked and asks the user to sign in again; after signing in the lock is off and the user is offered to set it again
- **AC-SET-006-06 — Forgotten PIN (BR-SET-005, DEC-221)**
  Given Ana, who set the PIN 1234 and no fingerprint, and forgot it
  When she signs in again from the lock with her password, or with her Google account when she has no password
  Then the lock is off, her data is untouched and she is offered a new PIN; with a wrong password, another Google account or no connection the app stays locked and says why
- **AC-SET-006-07 — Wrong PINs in a row (BR-SET-012)**
  Given the lock on
  When 5 wrong PINs are given in a row
  Then for 30 seconds not even the right PIN opens the app, also after closing and opening it, and the time left is told; from the tenth wrong one the wait is 5 minutes
- **AC-SET-006-08 — Logging out from the lock (DEC-221)**
  Given a locked app whose user remembers neither the PIN nor the password
  When they log out from the lock and confirm, a second time if changes would be lost
  Then the session and its data leave the device, the lock is off and the sign-in shows
- **AC-SET-006-09 — The lock covers a form without emptying it (BR-SET-001)**
  Given an expense with the amount 3,500 typed, and the app left for more than a minute
  When the user returns and enters the PIN
  Then the expense is still there with 3,500

**Edge cases**
- None.

**Assumptions**
- None.

**Traceability:** FR-SET-006 · BR-SET-005, BR-SET-011, BR-SET-012 · SRC L425 · DEC-135, DEC-170, DEC-221

### FR-SET-007 — Legal documents

**Description:** Privacy policy and terms of service.

**Actor:** user · **Trigger:** opening them

**Preconditions**
- None.

**Main flow**
1. The system shows the current version of each document in the app's language.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-SET-007-01 — Both documents**
  Given the privacy section
  When the user opens it
  Then the privacy policy and the terms of service are available

**Edge cases**
- Available offline in their last downloaded version.

**Traceability:** FR-SET-007 · SRC L429-432

### FR-SET-008 — Email and messages opt-out

**Description:** Stops optional emails and messages only.

**Actor:** user · **Trigger:** toggling

**Preconditions**
- None.

**Main flow**
1. The system stores the choice; optional emails stop (BR-SET-006).

**Alternative and error flows**
- None.

**Postconditions**
- Transactional emails and push notifications are unaffected.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| emailOptOut | boolean | yes | — | false | BR-SET-006 |

**Acceptance criteria**

- **AC-SET-008-01 — Transactional still sent (BR-SET-006)**
  Given the opt-out on
  When the user requests password recovery
  Then the recovery email is sent
- **AC-SET-008-02 — Optional stopped (BR-SET-006)**
  Given the opt-out on
  When the monthly summary would be emailed
  Then it is not sent

**Edge cases**
- None.

**Traceability:** FR-SET-008 · BR-SET-006 · DEC-041 · SRC L434-436

### FR-SET-009 — Delete all data

**Description:** Removes financial data; keeps the profile and settings.

**Actor:** user · **Trigger:** delete all data

**Preconditions**
- Connectivity (BR-SET-008).

**Main flow**
1. The system explains what will be deleted and that it cannot be undone, asks for the password and confirmation (BR-SET-008).
2. It deletes per BR-SET-007, restores the default categories and discards pending changes.
3. The session on this device ends and the sign-in says that the data was deleted (DEC-222).

**Alternative and error flows**
- **A1 — Wrong password** (BR-SET-008): nothing is deleted.

**Postconditions**
- The account is empty, with the default categories, the profile and the settings; signing in again brings them.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| password | secret | yes | current password | — | BR-SET-008 |

**Acceptance criteria**

- **AC-SET-009-01 — Data removed, profile kept (BR-SET-007)**
  Given Ana with accounts, transactions, a custom category and dark mode on
  When she deletes all data with her password and confirms
  Then she has no accounts or transactions, only the default categories, and dark mode is still on
- **AC-SET-009-02 — Wrong password (BR-SET-008)**
  Given the deletion request
  When she enters a wrong password
  Then nothing is deleted
- **AC-SET-009-03 — The session ends (DEC-222)**
  Given Ana, reading the app in Spanish, with a PIN and 2 changes waiting to be uploaded
  When she deletes all data and the server has deleted it
  Then nothing of her account stays on the phone but the language, the lock is off, and the sign-in shows in Spanish saying that her data was deleted

**Edge cases**
- Shopping lists she owns are deleted for their members; lists she joined are left.

**Traceability:** FR-SET-009 · BR-SET-007, BR-SET-008 · DEC-017, DEC-222 · SRC L438-440

### FR-SET-010 — Delete profile and all data

**Description:** Removes everything and ends every session.

**Actor:** user · **Trigger:** delete profile

**Preconditions**
- Connectivity.

**Main flow**
1. As FR-SET-009 step 1 (BR-SET-008).
2. The system deletes all data and the profile (BR-SET-007) and ends every session.

**Alternative and error flows**
- **A1 — Wrong password** (BR-SET-008): nothing is deleted.

**Postconditions**
- The email and username become available for new registrations.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| password | secret | yes | current password | — | BR-SET-008 |

**Acceptance criteria**

- **AC-SET-010-01 — Everything removed (BR-SET-007)**
  Given Ana deletes her profile with her password and confirms
  When she tries to log in
  Then the generic login error is shown, and "ana@example.com" can register again
- **AC-SET-010-02 — All devices signed out (BR-SET-008)**
  Given Ana signed in on two phones
  When she deletes her profile on one
  Then the other is signed out

**Edge cases**
- Counterparties of other users linked to her lose the link silently.

**Traceability:** FR-SET-010 · BR-SET-007, BR-SET-008 · DEC-017 · SRC L441

### FR-SET-011 — About the app

**Description:** Version, contact and links to the legal documents.

**Actor:** user · **Trigger:** opening "About"

**Preconditions**
- None.

**Main flow**
1. The system shows the app version, a contact address and links to FR-SET-007.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-SET-011-01 — Content**
  Given the about information
  When the user opens it
  Then the installed version, a contact address and the legal documents are shown

**Edge cases**
- None.

**Assumptions**
- The content is a team proposal.

**Traceability:** FR-SET-011 · SRC L442
