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

- **Statement:** The user can turn each notification type on or off, and choose the time of each scheduled type.
- **Source:** SRC L176-178, L424; DEC-085, DEC-086
- **Status:** confirmed
- **Rules:** BR-NOT-001, BR-NOT-002, BR-NOT-005, BR-NOT-006
- **Screen notes:** UI-NOT-001

### FR-NOT-004 — Push notifications

- **Statement:** The system shall deliver each notification to the inbox and, if its type is on, as a push notification on the user's devices.
- **Source:** SRC L174-178
- **Status:** assumed
- **Assumption:** The source describes the inbox; push delivery is implied by reminders and alerts that must reach the user outside the app.
- **Rules:** BR-NOT-002

### FR-NOT-005 — App usage reminder

- **Statement:** The system shall remind the user to use the app.
- **Source:** SRC L178; DEC-055, DEC-086
- **Status:** confirmed
- **Rules:** BR-NOT-003, BR-NOT-005, BR-NOT-006, BR-NOT-007

### FR-NOT-006 — Joint account activity

- **Statement:** The system shall notify the other members of a joint account when a member records a transaction in it: "<member> recorded a transaction in <account>".
- **Source:** DEC-104
- **Status:** confirmed
- **Rules:** BR-NOT-001, BR-NOT-002, BR-NOT-008

### FR-NOT-007 — Clear the notification history

- **Statement:** The user can clear the notification inbox; the entries received until then leave it on every device of the user and are not sent again.
- **Source:** DEC-212
- **Status:** assumed
- **Rules:** BR-NOT-004

### FR-NOT-008 — Notifications blocked by the device

- **Statement:** The system shall tell the user, in the notification preferences, when the device does not let the app show notifications, and give access to the device setting that allows them.
- **Source:** DEC-292
- **Status:** confirmed
- **Depends on:** FR-NOT-003, FR-NOT-004
- **Screen notes:** UI-NOT-004

## Business rules

### BR-NOT-001 — Notification types

- **Rule:** Types: app usage reminder, accounts (balance alerts), unsynced transactions (upload failures), budgets, planned payments (reminders), debts (overdue), goals (target reached), sharing (invitations and changes to shared items; DEC-117 removed approval events), warranties (expiry reminders), joint account activity and friends (BR-NOT-008); chat messages were withdrawn (DEC-217). All are on by default. Each type is scheduled or event (BR-NOT-006).
- **On violation:** —
- **Source:** SRC L178; DEC-040, DEC-016, DEC-086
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

### BR-NOT-005 — Times of scheduled notifications

- **Rule:** Each scheduled type (BR-NOT-006) has a time the user chooses in the notification settings: planned-payment reminders 09:00, overdue debts 09:00 (DEC-091), warranty reminders 09:00 (DEC-152) and app usage reminder 20:00 by default. Times are on the hour, 00:00 to 23:00 (24 choices), and apply in the user's time zone. Every hour on the hour the system sends what each user has due once its time has been reached that day, so a time zone whose offset is not whole hours receives it at the first hourly run after its time. Nothing is sent twice for the same user, type, local date and item.
- **On violation:** the time is not saved.
- **Source:** DEC-085
- **Status:** confirmed
- **Applies to:** FR-NOT-003, FR-NOT-005, FR-PLN-006

### BR-NOT-006 — Scheduled and event notifications

- **Rule:** Scheduled types are sent at the time of BR-NOT-005: planned payments, app usage reminder, warranties and debts. Event types are sent when their fact happens, once per crossing of their condition: accounts (minimum and maximum balance), budgets (tendency and exceeded), goals, sharing and unsynced transactions. An event alert turned on while its condition already holds stays fired without notifying, and notifies at the next crossing. Only scheduled types have a time.
- **On violation:** a time for an event type is not saved.
- **Source:** DEC-086
- **Status:** confirmed
- **Applies to:** FR-NOT-003, FR-NOT-004, FR-NOT-005, FR-ACC-004, FR-ACC-005, FR-BUD-006, FR-BUD-007, FR-XCT-007

### BR-NOT-007 — Deleted transactions count for the app usage reminder

- **Rule:** For BR-NOT-003, a transaction recorded on a day counts as recorded that day even if it is deleted later, the same day or after.
- **On violation:** —
- **Source:** DEC-055; product owner, 2026-12-07
- **Status:** assumed
- **Assumption:** The reminder asks the user to use the app; recording a transaction is using it, whatever happens to that transaction afterwards. Confirmed by the product owner, pending the client.
- **Applies to:** FR-NOT-005

### BR-NOT-008 — Notification types of social and sharing

- **Rule:** New event types, on by default and each one can be turned off: activity in joint accounts (FR-NOT-006: transactions of other members, outflows included, and payments of shared fixed expenses), a type of its own; friends (requests received and accepted, BR-SOC-003). Invitations and changes of shared things belong to the sharing type. A message that only tells the device to sync (FR-XCT-012) is not a notification: the user never sees it and no preference stops it.
- **On violation:** —
- **Source:** DEC-104, DEC-108, DEC-115, DEC-119, DEC-127, DEC-217
- **Status:** confirmed
- **Applies to:** FR-NOT-001, FR-NOT-002, FR-NOT-006

### BR-NOT-009 — Answering a reminder from the notification

- **Rule:** The push of the reminder of an occurrence that belongs to the user alone can be answered with paying it (receiving it, for an income) or skipping it. The answer opens the app on that occurrence, after the app lock when it is on, and the user confirms there (BR-XCT-010); nothing is recorded or skipped before. An occurrence already answered only shows its planned payment. The share of a shared fixed expense and every other notification have no answers.
- **On violation:** The user is told that the payment was already answered.
- **Source:** DEC-266
- **Status:** confirmed
- **Applies to:** FR-NOT-004, FR-PLN-006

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
