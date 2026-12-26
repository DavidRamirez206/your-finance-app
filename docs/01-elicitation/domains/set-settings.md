# SET — Settings, security & privacy

> Requirements catalog for the settings, security and privacy domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Appearance preferences, number format, month start day, app lock, legal documents, the email opt-out,
data deletion and the about information. Profile data is in AUT; local currency in CUR; notification
preferences in NOT. Settings also give access to managing accounts, categories, tags and notifications
(SRC L278-279, L420, L424), owned by their domains.

## Functional requirements

### FR-SET-001 — Light, dark or automatic appearance

- **Statement:** The user can choose light mode, dark mode or automatic; automatic follows the mode the device is using at each moment.
- **Source:** SRC L267; DEC-064
- **Status:** confirmed
- **Rules:** BR-AUT-010, BR-SET-001, BR-SET-009
- **Screen notes:** UI-SET-003

### FR-SET-002 — Feminine or neutral theme

- **Statement:** The user can switch between the neutral theme (default) and the feminine theme; icons and colors, charts included, change with the theme.
- **Source:** SRC L268; DEC-009, DEC-063, DEC-065
- **Status:** confirmed
- **Rules:** BR-AUT-010, BR-SET-001, BR-SET-010, BR-XCT-015
- **Screen notes:** UI-SET-003

### FR-SET-003 — Hide amounts

- **Statement:** The user can turn hide amounts on or off.
- **Source:** SRC L269; DEC-028
- **Status:** confirmed
- **Rules:** BR-AUT-010, BR-SET-001, BR-SET-002
- **Screen notes:** UI-SET-003

### FR-SET-004 — Number format

- **Statement:** The user can choose comma or dot as thousands separator; the other character becomes the decimal separator.
- **Source:** SRC L427; DEC-019
- **Status:** confirmed
- **Rules:** BR-SET-003, BR-XCT-002

### FR-SET-005 — Month start day

- **Statement:** The user can choose the day of the month (1–31) on which every calendar month starts.
- **Source:** SRC L428; DEC-022
- **Status:** confirmed
- **Rules:** BR-SET-004
- **Screen notes:** UI-SET-002

### FR-SET-006 — App lock

- **Statement:** The user can protect the app with a PIN or, when the device supports it, a fingerprint.
- **Source:** SRC L425
- **Status:** confirmed
- **Rules:** BR-SET-005, BR-SET-011, BR-SET-012

### FR-SET-007 — Legal documents

- **Statement:** The user can read the privacy policy and the terms of service.
- **Source:** SRC L429-432
- **Status:** confirmed

### FR-SET-008 — Email and messages opt-out

- **Statement:** The user can turn off optional emails and messages.
- **Source:** SRC L434-436; DEC-041
- **Status:** confirmed
- **Rules:** BR-SET-006

### FR-SET-009 — Delete all data

- **Statement:** The user can delete all their financial data while keeping their profile, after confirming.
- **Source:** SRC L438-440; DEC-017
- **Status:** confirmed
- **Rules:** BR-SET-007, BR-SET-008

### FR-SET-010 — Delete profile and all data

- **Statement:** The user can delete their profile together with all their data, after confirming.
- **Source:** SRC L441; DEC-017
- **Status:** confirmed
- **Rules:** BR-SET-007, BR-SET-008

### FR-SET-011 — About the app

- **Statement:** The user can see information about YourFinanceApp.
- **Source:** SRC L442
- **Status:** assumed
- **Assumption:** Content proposed: app version, contact, and links to the legal documents.

## Business rules

### BR-SET-001 — Switching appearance preferences

- **Rule:** Changing the appearance mode (or the device's mode while on automatic), theme, hide amounts or language takes effect immediately without losing data being entered or the current position in the app, and is stored as BR-AUT-010 describes. Turning the device, the app lock covering the app and the system closing it in the background do not lose data being entered either.
- **On violation:** —
- **Source:** SRC L267-269, L448; DEC-009, DEC-223
- **Status:** confirmed
- **Applies to:** FR-SET-001, FR-SET-002, FR-SET-003, FR-SET-006, FR-AUT-011

### BR-SET-002 — Scope of hide amounts

- **Rule:** With hide amounts on, every amount, balance and figure shown is masked, including charts' values, notifications shown on the device and images shared from dashboard or statistics cards. Amounts typed by the user while entering data are visible.
- **On violation:** —
- **Source:** SRC L269; DEC-028
- **Status:** assumed
- **Assumption:** Shared images are decided; notifications and data entry are team proposals.
- **Applies to:** FR-SET-003

### BR-SET-003 — Number format options

- **Rule:** Two options: "1,234.56" (comma for thousands, dot for decimals) and "1.234,56" (dot for thousands, comma for decimals). The default is the format customary in the country chosen at registration (for Colombia, "1.234,56").
- **On violation:** —
- **Source:** SRC L427; DEC-058
- **Status:** confirmed
- **Applies to:** FR-SET-004

### BR-SET-004 — Month start day

- **Rule:** Allowed values 1–31, default 1. Each calendar month runs from the start day to the day before the next start day. If the start day does not exist in a month, that month's period starts on its last day.
- **On violation:** —
- **Source:** SRC L428; DEC-022
- **Status:** confirmed
- **Applies to:** FR-SET-005, BR-TRX-020, BR-BUD-002

### BR-SET-005 — App lock

- **Rule:** The PIN has 4 digits and is set twice to confirm; one of 5 or 6 digits set before DEC-221 keeps working until it is changed. When the lock is on, the app asks for the PIN or fingerprint at start and after the time the user chose in the background: immediately, 1 minute (default) or 5 minutes (DEC-170). Fingerprint is offered only if the device supports it and always falls back to the PIN. Who forgets the PIN signs in again with the same account, with the password or with Google, which turns the lock off without touching any data, or logs out (DEC-221).
- **On violation:** Access is denied.
- **Source:** SRC L425; DEC-170, DEC-221
- **Status:** confirmed
- **Applies to:** FR-SET-006

### BR-SET-006 — Scope of the opt-out

- **Rule:** The opt-out stops reminders, summaries, news and promotions sent by email or message. Verification, password recovery, email change and security emails are always sent. Push notifications are not affected.
- **On violation:** —
- **Source:** SRC L436; DEC-041
- **Status:** confirmed
- **Applies to:** FR-SET-008

### BR-SET-007 — What deletion removes

- **Rule:** "Delete all data" removes the inbox notifications, the accounts chosen for the home, the record of uploaded changes, accounts, transactions, categories and tags created by the user (default categories are restored), counterparties, debts, planned payments, budgets, goals, shopping lists and their memberships, warranties, and group participation; it keeps the profile, the profile photo, settings and preferences, the added currencies, the home cards and the notification preferences (DEC-095), and ends the session on the device where it was asked (DEC-222). "Delete profile" removes all of that plus the profile and the profile photo, and ends every session. Shared things are handed over, not destroyed (BR-SHR-006); friends, friend requests, blocks, chats and streaks are removed only with the profile.
- **On violation:** —
- **Source:** SRC L440-441; DEC-017, DEC-060, DEC-061, DEC-095, DEC-106, DEC-222
- **Status:** confirmed
- **Applies to:** FR-SET-009, FR-SET-010

### BR-SET-008 — Deletion safeguards

- **Rule:** Both deletions require connectivity, an explicit confirmation stating that the action cannot be undone, and the user's password: the user signs in again with email and password, or chooses the Google account again when they signed in with Google, at most 5 minutes before the deletion (DEC-094). Pending offline transactions are discarded.
- **On violation:** The deletion does not start.
- **Source:** SRC L440-441; DEC-094
- **Status:** confirmed
- **Applies to:** FR-SET-009, FR-SET-010

### BR-SET-009 — Automatic appearance follows the device

- **Rule:** The appearance mode is light, dark or automatic; automatic is the default. On automatic, the app uses the device's current mode and changes at once when the device changes, including the device's own scheduled or sunset-based switching.
- **On violation:** —
- **Source:** DEC-064
- **Status:** confirmed
- **Applies to:** FR-SET-001

### BR-SET-010 — Theme colors

- **Rule:** The neutral theme uses strong colors that contrast with each other and the feminine theme pastel colors that contrast with each other; charts use the theme's series colors in a fixed order, so a category keeps its color when others are filtered out. Each theme has a light and a dark version chosen for that mode, not an automatic inversion. Colors with a fixed meaning (alerts, exceeded budgets) are the same in both themes and always come with a text or symbol.
- **On violation:** —
- **Source:** DEC-065
- **Status:** assumed
- **Assumption:** Strong and pastel colors are decided (DEC-065); fixed order, fixed-meaning colors and the palettes in UI-SET-004 are team proposals.
- **Applies to:** FR-SET-002

### BR-SET-011 — App lock that can no longer be read

- **Rule:** When the PIN of the app lock stored on the device can no longer be read (its key was invalidated or deleted by the device), the lock stays on and the app asks the user to sign in again, as with a forgotten PIN (BR-SET-005), which turns the lock off. The app never opens without the PIN, the fingerprint or a new sign-in.
- **On violation:** Access is denied; the user is told that the lock must be set again after signing in.
- **Source:** DEC-135
- **Status:** confirmed
- **Applies to:** FR-SET-006

### BR-SET-012 — Waiting after wrong PINs

- **Rule:** After 5 wrong PINs in a row the next one is accepted only 30 seconds after the last wrong one; from the tenth on, 5 minutes after it. The count is kept on the device when the app closes; a device clock moved back does not shorten the wait. The right PIN, the fingerprint or signing in again start the count over.
- **On violation:** The PIN is not checked; the user is told how long is left.
- **Source:** DEC-221
- **Status:** confirmed
- **Applies to:** FR-SET-006

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L267-269 | Toggling dark mode, theme or hide amounts must not crash the app. | reliability |
| SRC L425 | PIN or fingerprint protection when the device supports it. | security |
| SRC L429-441 | Privacy policy, terms of service and complete data deletion are available. | privacy |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-AUT-010 | Authentication | Where preferences are stored. |
| BR-XCT-002 | Cross-cutting | Separators in input and output. |
| BR-XCT-011 | Cross-cutting | Hide amounts in shared images. |
| BR-TRX-020 | Transactions | Calendar periods. |
