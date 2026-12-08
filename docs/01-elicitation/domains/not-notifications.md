# NOT — Notifications

> Requirements catalog for the notifications domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The in-app notification inbox, notification preferences, push delivery and the app usage reminder. The
events that trigger notifications are owned by their domains (ACC, BUD, PLN, DBT, GOL, SHP, XCT).

## Functional requirements

### FR-NOT-001 — Notification inbox

- **Statement:** The user can see all notifications, newest first, loaded progressively, with unread ones marked, and mark all as read at once.
- **Source:** SRC L176
- **Status:** confirmed
- **Rules:** BR-NOT-004
- **Screen notes:** UI-NOT-001

### FR-NOT-002 — Unread indicator

- **Statement:** The system shall indicate when there are unread notifications.
- **Source:** SRC L174
- **Status:** confirmed
- **Screen notes:** UI-NOT-001

### FR-NOT-003 — Notification preferences

- **Statement:** The user can turn each notification type on or off, and choose the time of each reminder type.
- **Source:** SRC L176-178, L424; DEC-085
- **Status:** confirmed
- **Rules:** BR-NOT-001, BR-NOT-002, BR-NOT-005
- **Screen notes:** UI-NOT-001

### FR-NOT-004 — Push notifications

- **Statement:** The system shall deliver each notification to the inbox and, if its type is on, as a push notification on the user's devices.
- **Source:** SRC L174-178
- **Status:** assumed
- **Assumption:** The source describes the inbox; push delivery is implied by reminders and alerts that must reach the user outside the app.
- **Rules:** BR-NOT-002

### FR-NOT-005 — App usage reminder

- **Statement:** The system shall remind the user to use the app.
- **Source:** SRC L178; DEC-055
- **Status:** confirmed
- **Rules:** BR-NOT-003

## Business rules

### BR-NOT-001 — Notification types

- **Rule:** Types: app usage reminder, accounts (balance alerts), unsynced transactions (upload failures), budgets, planned payments (reminders), debts (overdue), goals (target reached), sharing (invitations and changes to shared items), warranties (expiry reminders). All are on by default.
- **On violation:** —
- **Source:** SRC L178; DEC-040, DEC-016
- **Status:** assumed
- **Assumption:** The source lists most types and allows more; "sharing", "warranties" and the defaults are team proposals.
- **Applies to:** FR-NOT-003

### BR-NOT-002 — Delivery follows preferences

- **Rule:** A type turned off produces no push notification and no inbox entry. The email and messages opt-out (FR-SET-008) does not affect notifications. Per-item settings (an account's alerts, a budget's alerts, a planned payment's reminder) apply in addition to the type setting.
- **On violation:** —
- **Source:** SRC L176; DEC-041
- **Status:** assumed
- **Assumption:** Whether a disabled type still reaches the inbox is a team proposal.
- **Applies to:** FR-NOT-003, FR-NOT-004

### BR-NOT-003 — App usage reminder rule

- **Rule:** If no transaction has been recorded by the app usage reminder time on a day (20:00 by default, BR-NOT-005), in the user's time zone, the user receives one reminder that day.
- **On violation:** —
- **Source:** SRC L178; DEC-055
- **Status:** confirmed
- **Applies to:** FR-NOT-005

### BR-NOT-004 — Read state

- **Rule:** A notification becomes read when opened or when the user marks all as read.
- **On violation:** —
- **Source:** SRC L176
- **Status:** confirmed
- **Applies to:** FR-NOT-001

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L176 | The inbox loads progressively. | performance |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-ACC-004 | Accounts | Minimum balance alert. |
| FR-ACC-005 | Accounts | Maximum balance alert. |
| FR-BUD-006 | Budgets | Tendency to exceed. |
| FR-BUD-007 | Budgets | Exceeded. |
| FR-PLN-006 | Planned payments | Reminders. |
| FR-DBT-008 | Debts | Overdue debts. |
| FR-GOL-006 | Goals | Goal reached. |
| FR-XCT-007 | Cross-cutting | Upload failures. |
| FR-SET-008 | Settings | Email opt-out is separate. |

### BR-NOT-005 — Reminder times

- **Rule:** Each reminder type has a time the user chooses in the notification settings: planned-payment reminders 09:00 and app usage reminder 20:00 by default. Times are between 00:00 and 23:45 in steps of 15 minutes and apply in the user's time zone. A reminder is sent at its time on its day, once.
- **On violation:** the time is not saved.
- **Source:** DEC-085
- **Status:** confirmed
- **Applies to:** FR-NOT-003, FR-NOT-005, FR-PLN-006
