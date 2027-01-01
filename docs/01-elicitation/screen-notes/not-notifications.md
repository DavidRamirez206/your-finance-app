# NOT — Notifications: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-NOT-001 — Notifications screen

- **Where:** Opened from the bell in the toolbar.
- **Detail:** The bell shows a red dot when there are new notifications. The screen lists notifications, marks unread ones and offers "Mark all as read". A gear icon at the top right opens the notification switches. Each entry has the icon of its type on a disc, with a dot while it is unread; the notification of the device has the same icon.
- **Source:** SRC L174-178; DEC-318
- **Related:** FR-NOT-001, FR-NOT-002, FR-NOT-003

### UI-NOT-002 — Reminder times in the notification settings

- **Where:** Notification settings, next to the switch of each scheduled type.
- **Detail:** Each scheduled type shows its time (09:00, and 20:00 for the app usage reminder, by default); choosing it opens the clock of the phone, as when setting an alarm. Event types show no time. Every type has its icon and one line that says when it comes.
- **Source:** DEC-085, DEC-086, DEC-311, DEC-318
- **Related:** FR-NOT-003, BR-NOT-005, BR-NOT-006

### UI-NOT-003 — Answers on a reminder

- **Where:** The notification of the device for a planned payment.
- **Detail:** Three buttons: "Pay" ("Received" for an income), "Skip" and "In 2 hours". The first opens the sheet that confirms the payment, the second its question, and the third removes the notification until then without opening the app.
- **Source:** DEC-266, DEC-318
- **Related:** FR-PLN-006, FR-NOT-010, BR-NOT-009, BR-NOT-013

### UI-NOT-004 — Notifications blocked by the device

- **Where:** Notification settings, above the switches.
- **Detail:** A card with one line saying that the app's notifications are off on this phone, and "Turn on": the phone's own question, or its settings when it no longer asks. Every switch, time and day below is dimmed and does not respond, with what the user had chosen. When they are allowed the card leaves by itself and one notification shows how they arrive. With the alarms and reminders of the phone not allowed, a card says that they are needed for the options with a time, and that until then what was chosen can come up to 10 minutes late, and leads to the setting; the switches, times and days of the types with a time are dimmed and the others are not. With the app restricted while it is closed, another says that they may not arrive until it is opened. At the end of the list, one line tells where to remove the battery restrictions, for the makers that close the apps without telling them. The list of settings also says "Off on this phone", or "Alarms and reminders are not allowed".
- **Source:** DEC-292, DEC-314, DEC-316, DEC-319, DEC-329
- **Related:** FR-NOT-008

### UI-NOT-005 — The question at each entry

- **Where:** Over the app, each time the user enters it while the phone does not allow its notifications, once signed in and unlocked.
- **Detail:** A pop-up with the bell, "Turn on notifications", what is lost without them, "Turn on" and "Close". Coming back from the camera or the photos that the app opened is not entering. A celebration waits until it is closed. With the notifications allowed and the alarms and reminders not, another one alike, with a clock, "Allow alarms and reminders", what is lost without them, "Allow" and "Close"; who turns on the notifications in the first one sees it next.
- **Source:** DEC-314, DEC-329
- **Related:** FR-NOT-008

### UI-NOT-006 — An option that cannot be used

- **Where:** The alerts of an account, a joint account and a budget, and the reminders of a planned payment and of the warranties; over the inbox, only the line.
- **Detail:** The option is dimmed and does not respond. Over or under it, one line says that the notifications are off on this phone, or which kind is silenced, with "Turn on"; for what has a time, also that the alarms and reminders are not allowed, with "Allow".
- **Source:** DEC-314, DEC-329
- **Related:** FR-NOT-008

### UI-NOT-007 — Kinds of notifications in the phone

- **Where:** The phone's settings of the app.
- **Detail:** Reminders (planned payments, debts and warranties), Alerts (balances, budgets, goals and changes not uploaded), Other people (friends, invitations and joint accounts) and Your day and your week (the reminder of the days without records and the weekly summary). The first two appear over the screen; the others only arrive.
- **Source:** DEC-314, DEC-318
- **Related:** FR-NOT-004, FR-NOT-008, FR-NOT-009, FR-NOT-011

### UI-NOT-008 — Weekly summary

- **Where:** The notification settings, with the other types; the notification itself.
- **Detail:** "Weekly summary" with its switch and its time, which says that it comes on Mondays. The notification leads to the history, in the week it tells.
- **Source:** DEC-318
- **Related:** FR-NOT-011, BR-NOT-012

### UI-NOT-009 — The notifications of the app together

- **Where:** The notification list of the phone.
- **Detail:** Two or more are under one header with the name of the app; the phone shows how many there are and opens and closes them. Touching the header while it is closed opens the inbox. One alone has no header.
- **Source:** DEC-328
- **Related:** FR-NOT-004
