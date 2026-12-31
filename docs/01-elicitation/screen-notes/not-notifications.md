# NOT — Notifications: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-NOT-001 — Notifications screen

- **Where:** Opened from the bell in the toolbar.
- **Detail:** The bell shows a red dot when there are new notifications. The screen lists notifications, marks unread ones and offers "Mark all as read". A gear icon at the top right opens the notification switches.
- **Source:** SRC L174-178
- **Related:** FR-NOT-001, FR-NOT-002, FR-NOT-003

### UI-NOT-002 — Reminder times in the notification settings

- **Where:** Notification settings, next to the switch of each scheduled type.
- **Detail:** Each scheduled type shows its time (09:00, and 20:00 for the app usage reminder, by default); choosing it opens the clock of the phone, as when setting an alarm. Event types show no time.
- **Source:** DEC-085, DEC-086, DEC-311
- **Related:** FR-NOT-003, BR-NOT-005, BR-NOT-006

### UI-NOT-003 — Answers on a reminder

- **Where:** The notification of the device for a planned payment.
- **Detail:** Two buttons: "Pay" ("Received" for an income) and "Skip". The first opens the sheet that confirms the payment and the second its question.
- **Source:** DEC-266
- **Related:** FR-PLN-006, BR-NOT-009

### UI-NOT-004 — Notifications blocked by the device

- **Where:** Notification settings, above the switches.
- **Detail:** A card with one line saying that the phone blocks the app's notifications and a button that opens the phone's settings for them. It leaves by itself once they are allowed.
- **Source:** DEC-292
- **Related:** FR-NOT-008
