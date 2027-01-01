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

- **Statement:** The user can turn each notification type on or off, and choose the time of each scheduled type, at any minute of the day.
- **Source:** SRC L176-178, L424; DEC-085, DEC-086, DEC-311
- **Status:** confirmed
- **Rules:** BR-NOT-001, BR-NOT-002, BR-NOT-005, BR-NOT-006
- **Screen notes:** UI-NOT-001

### FR-NOT-004 — Push notifications

- **Statement:** The system shall deliver each notification to the inbox and, if its type is on, as a push notification on the user's devices, where several of them are kept together.
- **Source:** SRC L174-178; DEC-328
- **Status:** assumed
- **Assumption:** The source describes the inbox; push delivery is implied by reminders and alerts that must reach the user outside the app.
- **Rules:** BR-NOT-002, BR-NOT-014
- **Screen notes:** UI-NOT-009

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

- **Statement:** While the device does not let the app show notifications, the system shall ask the user to allow them each time they enter the app, and shall not let them use any option about notifications; while it does not let the app set alarms at an exact minute, the system shall do the same with that permission and with the options of what has a time. Closing either question leaves the rest of the app to use. The user is told when the device holds the reminders of the app while it is closed.
- **Source:** DEC-292, DEC-314, DEC-316, DEC-319, DEC-329
- **Status:** confirmed
- **Depends on:** FR-NOT-003, FR-NOT-004
- **Applied by:** FR-ACC-004, FR-ACC-005, FR-ACC-020, FR-BUD-006, FR-BUD-007, FR-PLN-006, FR-WAR-003
- **Screen notes:** UI-NOT-004, UI-NOT-005, UI-NOT-006

### FR-NOT-009 — Notifications without a connection

- **Statement:** The system shall notify the user on the device, also without a connection, of what the device can know by itself: the reminders of planned payments, debts, warranties and app usage, the weekly summary, and the alerts of the user's own accounts, budgets and goals.
- **Source:** DEC-313, DEC-318, DEC-331
- **Status:** confirmed
- **Depends on:** FR-NOT-004
- **Rules:** BR-NOT-002, BR-NOT-005, BR-NOT-006, BR-NOT-010
- **Screen notes:** UI-NOT-007

### FR-NOT-010 — Postpone a reminder

- **Statement:** The user can postpone the reminder of a planned payment from its notification.
- **Source:** DEC-318
- **Status:** confirmed
- **Depends on:** FR-PLN-006, FR-NOT-009
- **Rules:** BR-NOT-013
- **Screen notes:** UI-NOT-003

### FR-NOT-011 — Weekly summary

- **Statement:** The system shall sum up each week for the user once it has ended.
- **Source:** DEC-318
- **Status:** confirmed
- **Depends on:** FR-NOT-009
- **Rules:** BR-NOT-012, BR-NOT-002, BR-NOT-005, BR-SET-002
- **Screen notes:** UI-NOT-008

## Business rules

### BR-NOT-001 — Notification types

- **Rule:** Types: app usage reminder, accounts (balance alerts), unsynced transactions (upload failures), budgets, planned payments (reminders), debts (reminders and overdue, BR-DBT-023), goals (target reached), sharing (invitations and changes to shared items; DEC-117 removed approval events), warranties (expiry reminders), weekly summary (BR-NOT-012), joint account activity and friends (BR-NOT-008); chat messages were withdrawn (DEC-217). All are on by default. Each type is scheduled or event (BR-NOT-006).
- **On violation:** —
- **Source:** SRC L178; DEC-040, DEC-016, DEC-086, DEC-318, DEC-331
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

- **Rule:** If the user has recorded no transaction by the app usage reminder time on a day (20:00 by default, BR-NOT-005), in their time zone, they receive one reminder that day. What the other members record in a joint account is not theirs and does not count.
- **On violation:** —
- **Source:** SRC L178; DEC-055, DEC-312
- **Status:** confirmed
- **Applies to:** FR-NOT-005

### BR-NOT-004 — Read state

- **Rule:** A notification becomes read when opened or when the user marks all as read.
- **On violation:** —
- **Source:** SRC L176
- **Status:** confirmed
- **Applies to:** FR-NOT-001

### BR-NOT-005 — Times of scheduled notifications

- **Rule:** Each scheduled type (BR-NOT-006) has a time the user chooses in the notification settings: planned-payment reminders 09:00, debts 09:00 (DEC-091), warranty reminders 09:00 (DEC-152), weekly summary 09:00 (DEC-318) and app usage reminder 20:00 by default. A time is any minute from 00:00 to 23:59, and applies in the user's time zone. The reminders of a planned payment or of a debt come at its own time when it has one (BR-PLN-006, BR-DBT-023). Each notification is sent in the minute of its time, or as soon as it can be sent that same day, and never twice for the same user, type, local date and item.
- **On violation:** a time with seconds is not saved.
- **Source:** DEC-085, DEC-311, DEC-318, DEC-331
- **Status:** confirmed
- **Applies to:** FR-NOT-003, FR-NOT-005, FR-NOT-011, FR-PLN-006

### BR-NOT-006 — Scheduled and event notifications

- **Rule:** Scheduled types are sent at the time of BR-NOT-005: planned payments, app usage reminder, warranties, debts and weekly summary. Event types are sent when their fact happens, once per crossing of their condition: accounts (minimum and maximum balance), budgets (tendency and exceeded), goals (half and all of the target), sharing and unsynced transactions. An event alert turned on while its condition already holds stays fired without notifying, and notifies at the next crossing. Only scheduled types have a time.
- **On violation:** a time for an event type is not saved.
- **Source:** DEC-086, DEC-318
- **Status:** confirmed
- **Applies to:** FR-NOT-003, FR-NOT-004, FR-NOT-005, FR-NOT-011, FR-ACC-004, FR-ACC-005, FR-BUD-006, FR-BUD-007, FR-XCT-007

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

- **Rule:** The push of the reminder of an occurrence that belongs to the user alone can be answered with paying it (receiving it, for an income) or skipping it, and on the device it can be postponed (BR-NOT-013). The answer opens the app on that occurrence, after the app lock when it is on, and the user confirms there (BR-XCT-010); nothing is recorded or skipped before. An occurrence already answered only shows its planned payment. The share of a shared fixed expense and every other notification have no answers.
- **On violation:** The user is told that the payment was already answered.
- **Source:** DEC-266
- **Status:** confirmed
- **Applies to:** FR-NOT-004, FR-PLN-006

### BR-NOT-010 — One notification, wherever it is raised

- **Rule:** A notification that both the server and a device can raise has one identity, made from the user and what it tells: the kind, the item and its date or the change that caused it. Whoever raises it second finds it already there: it is one entry in the inbox and it is shown once on each device. Opening or clearing it anywhere counts for both.
- **On violation:** —
- **Source:** DEC-313
- **Status:** confirmed
- **Applies to:** FR-NOT-001, FR-NOT-004, FR-NOT-005, FR-NOT-009, FR-PLN-006

### BR-NOT-011 — Texts of the reminders

- **Rule:** The app usage reminder has seven texts, one per local day in turn, so two days in a row never say the same. When a personal streak of 2 days or more ends that day because the day has not counted (BR-STK-001), its text names the streak instead. The reminder of a planned payment says how many days are left (today, tomorrow or in N days), or asks whether it was paid when its date passed, its amount unless hide amounts is on (BR-SET-002), and a suggestion that changes with the occurrence and the day. The texts are in the user's language when the notification is raised.
- **On violation:** —
- **Source:** DEC-312, DEC-318
- **Status:** confirmed
- **Applies to:** FR-NOT-005, FR-PLN-006, FR-WAR-003

### BR-NOT-012 — What the weekly summary says

- **Rule:** On each Monday, at the time of its type (09:00 by default, BR-NOT-005), the device sums up the week from Monday to Sunday that ended the day before: the expenses of the week, how much more or less they are than those of the week before, as a whole percentage, the category with the most expenses, and how many payments are due in the week that starts. The figures are those of the statistics (BR-STA-001 to BR-STA-003) with what the device knows. What cannot be told is left out: the comparison without expenses in one of the two weeks or above 999 %, the category without expenses, and the payments when there are none. With hide amounts on, it tells neither the amount nor the percentage. A week with neither income nor expenses has no summary. One that could not be shown on Monday is not shown another day.
- **On violation:** —
- **Source:** DEC-318
- **Status:** confirmed
- **Applies to:** FR-NOT-011

### BR-NOT-013 — A postponed reminder

- **Rule:** The reminder of an occurrence that belongs to the user alone can be postponed 2 hours, as many times as the user wants. It leaves the notifications of the device and comes again on that device 2 hours later, if the occurrence is still pending and its type is on, with what is true then. It is the same notification: the inbox gets no other entry (BR-NOT-010), and the reminders of the planned payment do not change. When the device was off at that moment, it comes when it is turned on.
- **On violation:** —
- **Source:** DEC-318
- **Status:** confirmed
- **Applies to:** FR-NOT-010

### BR-NOT-014 — The newest one about the same thing

- **Rule:** When a device shows a notification that tells how something stands, the earlier ones about the same thing leave the notifications of that device: the reminders of one date of a planned payment or of one installment of a bank loan, those of one debt with its overdue notice, those of one warranty, and the alerts of one account, one budget or one goal; the app usage reminder and the weekly summary, each by its type. The inbox keeps every entry. Notifications about what someone did are never replaced.
- **On violation:** —
- **Source:** DEC-318, DEC-331
- **Status:** confirmed
- **Applies to:** FR-NOT-004, FR-NOT-009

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
| FR-DBT-022 | Debts | Reminders before the due date. |
| FR-GOL-006 | Goals | Goal reached. |
| FR-XCT-007 | Cross-cutting | Upload failures. |
| FR-SET-008 | Settings | Email opt-out is separate. |
