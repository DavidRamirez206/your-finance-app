# NOT — Notifications: specification

> Detailed specification of the notifications domain.
> Requirements: `../01-elicitation/domains/not-notifications.md`.

## 1. Overview

Notifications reach the user in an in-app inbox and, when the type is on, as push notifications on
their devices. Each domain raises its own events; this domain stores them, applies preferences and
handles the app usage reminder.

## 2. Entities

### Notification

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| type | Notification type | enum | yes | BR-NOT-001 | — | system |
| title / body | Text in the user's language | text | yes | — | — | system |
| target | Record it refers to | reference | no | — | — | system |
| createdAt | When | datetime | yes | UTC | — | system |
| read | Read state | boolean | yes | BR-NOT-004 | false | system |

### Preferences

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| enabledTypes | Types on | set | yes | BR-NOT-001 | all on | user |
| reminderTimes | Time of each scheduled type | time per type | yes | BR-NOT-005: any minute, 00:00–23:59; BR-NOT-006: scheduled types only | planned payments, overdue debts, warranties and weekly summary 09:00, app usage reminder 20:00 | user |
| postponedUntil | When a postponed reminder comes again | datetime per reminder | no | BR-NOT-013: 2 hours after it is postponed; kept only on that device | — | user |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Unread: delivered
    Unread --> Read: opened or "mark all as read"
```

## 4. Domain invariants

- BR-NOT-002 — A type turned off produces neither push nor inbox entry.
- BR-NOT-010 — A notification that the server and a device can both raise is one: one inbox entry, shown once on each device.
- BR-NOT-006 — Scheduled types (planned payments, app usage reminder, warranties, debts, weekly summary) are sent at the user's chosen time in the user's time zone, never twice for the same type, local date and item. Event types (accounts, budgets, goals, sharing, unsynced transactions) are sent when their fact happens, once per crossing; turning one on while its condition holds leaves it fired without notifying.

## 5. Events and notifications

Consumes: MinimumBalanceReached, MaximumBalanceReached (ACC); BudgetAtRisk, BudgetExceeded (BUD);
ReminderDue (PLN); DebtOverdue (DBT); GoalHalfway, GoalReached (GOL); UploadFailed (XCT); sharing events (SHP, GRP);
warranty reminders (WAR).

| Timing (BR-NOT-006) | Types | When |
|---|---|---|
| scheduled | planned payments, app usage reminder, warranties, debts, weekly summary (on Mondays) | in the minute of the user's chosen time of that local day, or as soon as they can be sent that same day (BR-NOT-005) |
| event | accounts, budgets, goals, sharing, unsynced transactions | when the condition becomes true, once per crossing |

The unsynced-transactions notification is raised on the device, which is the only party that knows an
upload stopped; its inbox entry exists only on that device. So is the weekly summary, whose figures are those of the
statistics of the device (BR-NOT-012). The reminders and the alerts that the device can know are
raised by it too, also without a connection (FR-NOT-009).

## 6. Permissions

Each user sees only their notifications.

## 7. Functional requirements

### FR-NOT-001 — Notification inbox

**Description:** All notifications, newest first, with read state and "mark all as read".

**Actor:** user · **Trigger:** opening notifications

**Preconditions**
- None.

**Main flow**
1. The system lists notifications newest first, loading more as the user advances; unread ones are marked.
2. Opening one marks it read (BR-NOT-004) and leads to its target.
3. "Mark all as read" marks every one read.

**Alternative and error flows**
- **A1 — Empty**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-NOT-004 |

**Acceptance criteria**

- **AC-NOT-001-01 — Open marks read (BR-NOT-004)**
  Given 3 unread notifications
  When the user opens one
  Then 2 remain unread
- **AC-NOT-001-02 — Mark all (BR-NOT-004)**
  Given 3 unread notifications
  When the user marks all as read
  Then none is unread

**Edge cases**
- A notification whose target was deleted opens without navigating and says the item no longer exists.

**Traceability:** FR-NOT-001 · BR-NOT-004 · SRC L176

### FR-NOT-002 — Unread indicator

**Description:** Indicates unread notifications exist.

**Actor:** system · **Trigger:** unread count changes

**Preconditions**
- None.

**Main flow**
1. The indicator is shown while at least one notification is unread.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-NOT-002-01 — Shown and cleared**
  Given 1 unread notification
  When the user marks it read
  Then the indicator disappears

**Edge cases**
- None.

**Traceability:** FR-NOT-002 · SRC L174

### FR-NOT-003 — Notification preferences

**Description:** Each type can be turned on or off; each scheduled type has its time.

**Actor:** user · **Trigger:** notification settings

**Preconditions**
- None.

**Main flow**
1. The system lists the types of BR-NOT-001 with their state; the user toggles them; the system stores them in the profile.
2. For each scheduled type the system shows its time; the user can change it to any minute from 00:00 to 23:59 (BR-NOT-005). Event types have no time (BR-NOT-006).

**Alternative and error flows**
- **A1 — Time with seconds** (BR-NOT-005): not saved.
- **A2 — Time for an event type** (BR-NOT-006): not saved.

**Postconditions**
- Delivery follows BR-NOT-002; reminders arrive at their type's time, or at the one of their planned payment (BR-PLN-006).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| enabledTypes | set | yes | BR-NOT-001 | all on | BR-NOT-001, BR-NOT-002 |
| reminderTime | time | per scheduled type | any minute, 00:00–23:59 | 09:00 planned payments, overdue debts and warranties; 20:00 app usage reminder | BR-NOT-005, BR-NOT-006 |

**Acceptance criteria**

- **AC-NOT-003-01 — Types listed (BR-NOT-001)**
  Given the notification settings
  When they open
  Then they list app usage reminder, accounts, unsynced transactions, budgets, planned payments, debts, goals, sharing and warranties, all on
- **AC-NOT-003-02 — Off means nothing (BR-NOT-002)**
  Given budgets turned off
  When a budget is exceeded
  Then no push and no inbox entry are produced
- **AC-NOT-003-03 — Default reminder times (BR-NOT-005)**
  Given a new user
  When the notification settings open
  Then planned payments, overdue debts and warranties show 09:00 and the app usage reminder shows 20:00
- **AC-NOT-003-04 — Any minute (BR-NOT-005)**
  Given the planned-payment reminder time
  When the user sets 07:23
  Then it is saved, and the reminders of that day come at 07:23; and when 07:23:30 is set, it is not saved
- **AC-NOT-003-05 — Only scheduled types have a time (BR-NOT-006)**
  Given the accounts type, which is an event type
  When a time of 07:00 is set for it
  Then it is not saved

**Edge cases**
- Per-item settings still apply when the type is on (BR-NOT-002).

**Traceability:** FR-NOT-003 · BR-NOT-001, BR-NOT-002, BR-NOT-005, BR-NOT-006 · DEC-085, DEC-086, DEC-311 · SRC L176-178, L424

### FR-NOT-004 — Push notifications

**Description:** Notifications of enabled types also arrive as push on the user's devices.

**Actor:** system · **Trigger:** a notification is created

**Preconditions**
- The device allows notifications.

**Main flow**
1. The system stores the notification and sends a push to every signed-in device (BR-NOT-002).
2. The device shows it in the place of the earlier one about the same thing (BR-NOT-014).

**Alternative and error flows**
- **A1 — Device disallows notifications**: only the inbox entry.

**Postconditions**
- Push content respects hide amounts (BR-SET-002).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-NOT-002 |

**Acceptance criteria**

- **AC-NOT-004-01 — Every device (BR-NOT-002)**
  Given a user signed in on two phones
  When a goal is reached
  Then both phones receive one push and the inbox has one entry
- **AC-NOT-004-02 — Email opt-out irrelevant (BR-NOT-002)**
  Given the email and messages opt-out on
  When a budget is exceeded
  Then the push is still sent
- **AC-NOT-004-03 — The newest one about the same payment (BR-NOT-014)**
  Given a phone that shows "Rent is due today" and "Water is due today" since yesterday, both still pending
  When "Did you pay Rent?" is shown
  Then the phone shows that one and the one of "Water", and the inbox has the three
- **AC-NOT-004-04 — Several together (DEC-328)**
  Given a phone that shows the reminder of "Rent"
  When the one of "Water" and the alert of a budget are shown
  Then the three are in one group, each with its own answers and what it opens; the group itself opens the inbox; and once the three are gone, the group is gone too

**Edge cases**
- None.

**Assumptions**
- Push delivery is a team proposal.

**Traceability:** FR-NOT-004 · BR-NOT-002, BR-NOT-014 · DEC-041, DEC-318 · SRC L174-178

### FR-NOT-005 — App usage reminder

**Description:** A reminder at the chosen time (20:00 by default) on days without recorded transactions.

**Actor:** system · **Trigger:** the app usage reminder time of the user's day (BR-NOT-005); a scheduled type (BR-NOT-006)

**Preconditions**
- App usage reminder type on.

**Main flow**
1. At the app usage reminder time (20:00 by default), if the user recorded no transaction that day, the system sends one reminder (BR-NOT-003).

**Alternative and error flows**
- None.

**Postconditions**
- At most one per local day.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-NOT-003 |

**Acceptance criteria**

- **AC-NOT-005-01 — Day without transactions (BR-NOT-003)**
  Given no transaction recorded on 2026-03-10
  When 20:00 arrives
  Then one reminder is sent
- **AC-NOT-005-02 — Day with a transaction (BR-NOT-003)**
  Given an expense recorded at 12:00 on 2026-03-11
  When 20:00 arrives
  Then no reminder is sent
- **AC-NOT-005-03 — A streak that ends today (BR-NOT-011)**
  Given a personal streak of 5 days that counted 2026-03-09, and nothing recorded nor counted on 2026-03-10
  When 20:00 arrives
  Then the only reminder of that day names the streak of 5 days
- **AC-NOT-005-04 — A streak that does not end today (BR-NOT-011)**
  Given a streak of 5 days that already counted 2026-03-10, or one of 1 day that counted 2026-03-09, and nothing recorded on 2026-03-10
  When 20:00 arrives
  Then the reminder is the one of that day, without the streak

**Edge cases**
- Transactions recorded offline that day count once they are uploaded; one uploaded after the reminder time does not undo a reminder already sent.
- A transaction recorded and later deleted that day counts: it was recorded (BR-NOT-007).
- What another member records in a joint account does not count: the user recorded nothing (BR-NOT-003).
- A reminder that could not be sent during the day is not sent the next one.
- Without a connection, the device knows the streak by the last answer of the server: a day that counted on another device since then is not known, and the reminder can still name the streak.

**Assumptions**
- BR-NOT-007: deleted transactions count as recorded (product owner, pending the client).

**Traceability:** FR-NOT-005 · BR-NOT-003, BR-NOT-005, BR-NOT-006, BR-NOT-007, BR-NOT-010, BR-NOT-011, BR-STK-001 · DEC-055, DEC-085, DEC-086, DEC-311, DEC-312, DEC-318 · SRC L178

### FR-NOT-006 — Joint account activity

**Actor:** system · **Trigger:** a member records a transaction in a joint account

**Main flow**
1. The other members get "<member> recorded a transaction in <account>" (joint account activity type, BR-NOT-008), with amounts hidden when hide amounts is on (NFR-PRIV-003).

**Acceptance criteria**

- **AC-NOT-006-01 — Others are told (BR-NOT-008)**
  Given the joint account "House" of Ana and Luis
  When Ana records a transfer into it
  Then Luis gets "Ana recorded a transaction in House" and Ana gets nothing
- **AC-NOT-006-02 — Can be turned off (BR-NOT-002)**
  Given Luis turned joint account activity off
  When Ana records a transaction in "House"
  Then Luis gets no push and no inbox entry
- **AC-NOT-006-04 — Its own type, on by default (BR-NOT-008)**
  Given Luis never changed his notification preferences and turned sharing notifications off
  When Ana spends 40,000.00 from "House"
  Then Luis gets the joint account activity notification
- **AC-NOT-006-03 — Sync notices are not notifications (BR-NOT-008)**
  Given Luis turned every notification type off
  When Ana changes something they share
  Then Luis's device still learns there are changes, and Luis sees nothing

**Traceability:** FR-NOT-006 · BR-NOT-001, BR-NOT-002, BR-NOT-008 · DEC-104, DEC-115, DEC-117, DEC-119

### FR-NOT-007 — Clear the notification history

**Actor:** user · **Trigger:** clearing the inbox

**Main flow**
1. After confirming, every entry received until that moment leaves the inbox and counts as read, on every device of the user (DEC-212).

**Alternative and error flows**
- **A1 — Without a connection**: the inbox clears on the device at once and the change is uploaded later (BR-XCT-005).

**Acceptance criteria**

- **AC-NOT-007-01 — Inbox cleared (BR-NOT-004)**
  Given Ana has 3 notifications, 1 of them unread
  When she clears the history and confirms
  Then her inbox is empty, the unread indicator is gone, and her other device shows the same after syncing
- **AC-NOT-007-02 — Declining keeps everything**
  Given Ana has 3 notifications
  When she clears the history and declines the confirmation
  Then the 3 notifications stay
- **AC-NOT-007-03 — Later notifications arrive (BR-NOT-006)**
  Given Ana cleared her history at 10:00, after the app usage reminder of the day
  When the reminders are evaluated again at 11:00 and Luis sends her a friend request at 11:05
  Then the reminder of the day is not sent again and the request appears in the inbox

**Traceability:** FR-NOT-007 · BR-NOT-004, BR-NOT-006, BR-XCT-005 · DEC-212

### FR-NOT-008 — Notifications blocked by the device

**Actor:** user, system · **Trigger:** entering the app, coming back to it, or a change of what the device allows

**Preconditions**
- The user is signed in and, with the app lock on, has unlocked it.

**Main flow**
1. The system checks whether the device lets the app show notifications: the permission of the app, and the kinds of notifications that the user has not silenced on the device.
2. When it does not, the system asks the user to allow them, saying what is lost without them.
3. The user accepts: the system asks the device for the permission or, when the device no longer asks, gives access to its setting.
4. When they are allowed, the system sends one notification that shows how they arrive, and every option about notifications can be used.

**Alternative and error flows**
- **A1 — The user closes the question**: the rest of the app is used as usual, and the system asks again the next time the user enters the app.
- **A2 — The user refuses the permission**: as A1.
- **A3 — The device setting cannot be opened**: the user is told.
- **A4 — Only one kind is silenced**: the system does not ask; only the options of that kind cannot be used, and the way to allow it leads to that kind.
- **A5 — The device does not allow alarms at an exact minute (DEC-329)**: once the notifications are allowed, the system asks for the alarms each time the user enters the app, and gives access to the device setting; the question can be closed as the other one. The options of the types with a time (BR-NOT-006) cannot be used, each place says why with the way to allow the alarms, and the other options can. What was chosen stays, and comes within the 10 minutes after its time.
- **A6 — The device restricts the app while it is closed (DEC-316)**: the notification preferences say that the reminders may not arrive until the app is opened, and give access to the device setting; every option can still be used.

**Options about notifications**

| Option | Type | Defined in |
|---|---|---|
| Types on or off, their times and the days of the warranty reminders | each one its own | FR-NOT-003, FR-WAR-003 |
| Balance alerts of an account and of a joint account | accounts | FR-ACC-004, FR-ACC-005, FR-ACC-020 |
| Alerts of a budget | budgets | FR-BUD-006, FR-BUD-007 |
| Reminders of a planned payment and their time | planned payments | FR-PLN-006 |

**Postconditions**
- What the user had chosen in those options has not changed.

**Acceptance criteria**

- **AC-NOT-008-01 — Blocked, it is said**
  Given a device that blocks the notifications of the app
  When the notification preferences open
  Then the user is told, with the way to allow them
- **AC-NOT-008-02 — Allowed afterwards**
  Given the notice of AC-NOT-008-01, on a device that no longer asks for the permission
  When the user allows the notifications in the device setting and comes back
  Then the notice is gone and no preference has changed
- **AC-NOT-008-03 — Allowed, nothing is said**
  Given a device that allows the notifications of the app
  When the notification preferences open
  Then there is no notice and every option can be used
- **AC-NOT-008-04 — Asked each time the user enters**
  Given a device that blocks the notifications of the app
  When Ana opens the app, leaves it and enters again
  Then she is asked to allow them both times, and not when she comes back from taking a photo that the app asked for
- **AC-NOT-008-05 — The question can be closed**
  Given the question of AC-NOT-008-04
  When Ana closes it
  Then she records an expense as usual, and she is asked again the next time she enters
- **AC-NOT-008-06 — No option about notifications can be used**
  Given a device that blocks the notifications of the app, and "Wallet" with a minimum balance alert at 500.00
  When Ana opens each option of the table above
  Then none of them can be changed, each one says why with the way to allow the notifications, and the alert of "Wallet" stays at 500.00
- **AC-NOT-008-07 — One kind silenced**
  Given a device where only the alerts of the app are silenced
  When Ana edits an account and a planned payment
  Then the balance alerts cannot be used and it is said that alerts are silenced, and the reminders of the planned payment can
- **AC-NOT-008-08 — What came meanwhile (DEC-313)**
  Given a device that blocks the notifications of the app, the reminder of "Rent" at 09:00 today and the one of "Water" yesterday
  When Ana allows them at 10:00
  Then the one of "Rent" is shown and the one of "Water" is not; both are in the inbox
- **Withdrawn: AC-NOT-008-09** — Test notification (DEC-319: the app has none)
- **AC-NOT-008-10 — Without alarms at the exact minute**
  Given a device that allows the notifications of the app but not alarms at an exact minute
  When the reminder of "Rent" is due at 09:00
  Then it arrives between 09:00 and 09:10, and the notification preferences say it with the way to allow them
- **AC-NOT-008-11 — Restricted while the app is closed (DEC-316)**
  Given a device that allows the notifications of the app and restricts it while it is closed
  When Ana opens the notification preferences
  Then she is told that the reminders may not arrive until she opens the app, with the way to change it, and every option can be used
- **AC-NOT-008-12 — The alarms are asked for too (DEC-329)**
  Given a device that allows neither the notifications of the app nor alarms at an exact minute
  When Ana enters, allows the notifications, closes the question that follows, leaves the app and enters again
  Then the question that follows is the one of the alarms, and it is the only one she is asked when she enters again; with both allowed she is asked nothing
- **AC-NOT-008-13 — Nothing with a time can be set without them (DEC-329)**
  Given a device that allows the notifications of the app but not alarms at an exact minute, and "Rent" with a reminder one day before at 18:30
  When Ana opens the options about notifications
  Then the reminders of a planned payment, those of the warranties, and the types with a time cannot be changed, each place says why with the way to allow the alarms, "Rent" keeps its reminder, and the alerts of an account and of a budget can be changed

**Edge cases**
- The permission is taken away while the app is closed: the user is asked the next time they enter.
- The question waits while the app is locked, and a celebration waits until the question is closed.
- An option that was open when the notifications were blocked cannot be used from that moment.

**Traceability:** FR-NOT-008 · FR-NOT-001, FR-NOT-003, FR-NOT-004, BR-NOT-002 · DEC-292, DEC-313, DEC-314, DEC-315, DEC-316, DEC-319

### FR-NOT-009 — Notifications without a connection

**Description:** What the device can know by itself is told by the device, with or without a connection.

**Actor:** system · **Trigger:** the moment of a reminder; a change recorded on the device

**Preconditions**
- A user is signed in on the device, and its type is on (BR-NOT-002).

**Main flow**
1. The device knows the next moment at which it has something to tell: the reminders of the planned payments, the overdue debts, the warranties and the app usage, at the times of BR-NOT-005. When that moment comes, it tells what is due.
2. After each change recorded on the device, it looks at the alerts that are on: the balances of the user's own accounts, their budgets and their goals. One whose condition starts to hold is told at once (BR-NOT-006).
3. Each notification is written in the inbox and shown, unless it was already told on the device (BR-NOT-010).

**Alternative and error flows**
- **A1 — The device was off at that moment**: what is still of the same day is told when it is turned on; an overdue debt and a warranty also on a later day.
- **A2 — The first time the device looks, or its clock goes back**: what was due before is not told.
- **A3 — Answered meanwhile**: a payment made or skipped, or a debt closed, is not told; if it had been, its notification leaves the device.
- **A4 — The session ended**: nothing is told.

**Postconditions**
- The notification is in the inbox once, on this device and, when there is a connection, on the others.

**Data and validations**

| What is told | From | Without a connection |
|---|---|---|
| Reminders of planned payments, and the share of a shared fixed expense | what the device has | yes |
| Overdue debts, warranties, app usage | what the device has | yes |
| Balance alerts of the user's own accounts, budgets, goals | what the device has | yes, for what changed on the device |
| Alerts of joint accounts, shared things, friends | what others do | no |

**Acceptance criteria**

- **AC-NOT-009-01 — A reminder without a connection (BR-NOT-005)**
  Given a device without a connection since 2026-03-10, and "Rent" due 2026-03-11 reminded on the due date at 09:00
  When 2026-03-11 09:00 arrives, with the app closed
  Then the reminder of "Rent" is shown at 09:00 and is in the inbox
- **AC-NOT-009-02 — An alert without a connection (BR-NOT-006)**
  Given a device without a connection, and "Wallet" with 100,000.00 and a minimum balance alert at 50,000.00
  When Ana records an expense of 60,000.00 and then another of 10,000.00
  Then she is told once that the balance of "Wallet" is 40,000.00, and nothing with the second expense
- **AC-NOT-009-03 — Told once (BR-NOT-010)**
  Given the alert of AC-NOT-009-02
  When the device connects, the expense is uploaded and the server tells the same alert
  Then it is not shown again, and the inbox has one entry
- **AC-NOT-009-04 — The device was off**
  Given "Rent" due 2026-03-11 reminded on the due date at 09:00, and the device off from 08:00
  When it is turned on at 18:30 of that day
  Then the reminder is shown then; and turned on at 08:00 of the next day, it is not
- **AC-NOT-009-05 — The first time, and a clock that goes back**
  Given "Rent" due today and reminded at 09:00
  When Ana signs in on a new device at 10:00
  Then the device does not tell the reminder of 09:00; and when the clock of the device is set to 08:00 of that day, what was told is not told again
- **AC-NOT-009-06 — Answered meanwhile**
  Given the reminder of "Rent" shown at 09:00
  When Ana confirms the payment at 09:30 from the app
  Then the reminder leaves the device, and the inbox keeps it
- **AC-NOT-009-07 — The session ended**
  Given "Rent" due 2026-03-11 reminded at 09:00
  When Ana signs out on 2026-03-10
  Then the device tells nothing on 2026-03-11

**Edge cases**
- The time zone of the device changes: the next moment is worked out again with the new one.
- The type is turned off or its time changes: the next moment is worked out again at once.
- Two devices without a connection tell the same reminder: each one shows it once, and the inbox has one entry.
- An alert that is turned on while its condition holds says nothing until it stops holding and holds again (BR-NOT-006).

**Traceability:** FR-NOT-009 · FR-NOT-004, BR-NOT-002, BR-NOT-005, BR-NOT-006, BR-NOT-010 · DEC-313, DEC-315

### FR-NOT-010 — Postpone a reminder

**Description:** The reminder of a planned payment comes again 2 hours later, as an alarm that is postponed.

**Actor:** user · **Trigger:** postponing the reminder from its notification

**Preconditions**
- The notification is the reminder of an occurrence that belongs to the user alone (BR-NOT-009).

**Main flow**
1. The user postpones the reminder. It leaves the notifications of the device, and nothing is recorded, skipped or opened.
2. 2 hours later the device notifies it again with what is true then (BR-NOT-013), and it can be answered or postponed again.

**Alternative and error flows**
- **A1 — Paid or skipped meanwhile**: it does not come again.
- **A2 — The type was turned off meanwhile**: it does not come again (BR-NOT-002).

**Postconditions**
- The occurrence and its reminders are as they were, and the inbox has one entry.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-NOT-013 |

**Acceptance criteria**

- **AC-NOT-010-01 — Two hours later (BR-NOT-013)**
  Given the reminder of "Rent", due today, shown at 09:00
  When the user postpones it at 09:10
  Then it leaves the notifications, it comes again at 11:10, also without a connection, and the inbox still has one entry for it
- **AC-NOT-010-02 — Paid meanwhile (BR-NOT-013)**
  Given that reminder postponed at 09:10
  When "Rent" is confirmed at 10:00
  Then nothing comes at 11:10
- **AC-NOT-010-03 — The device was off (BR-NOT-013)**
  Given that reminder postponed at 09:10 and the device turned off from 10:00 to the next day at 08:00
  When the device is turned on
  Then the reminder comes and asks whether "Rent", due yesterday, was paid
- **AC-NOT-010-04 — Its type was turned off (BR-NOT-002)**
  Given that reminder postponed at 09:10
  When the planned payments type is turned off at 10:00
  Then nothing comes at 11:10

**Edge cases**
- Postponed again before it comes: the 2 hours count from the last time.
- Other reminders of the same occurrence come at their own time all the same.
- The app stopped being allowed to notify meanwhile: it comes when it is allowed again that same day (FR-NOT-008).

**Assumptions**
- The 2 hours are a proposal of the team.

**Traceability:** FR-NOT-010 · BR-NOT-002, BR-NOT-009, BR-NOT-010, BR-NOT-013 · DEC-318

### FR-NOT-011 — Weekly summary

**Description:** On Mondays, one notification with how the week that ended went.

**Actor:** system · **Trigger:** the time of the weekly summary (BR-NOT-005) on a Monday of the user

**Preconditions**
- Weekly summary type on, and an income or an expense in the week that ended.

**Main flow**
1. On Monday at the time of the type (09:00 by default) the device notifies the summary of the week from Monday to Sunday that ended the day before (BR-NOT-012), with or without a connection.
2. Opening it shows the transactions of that week.

**Alternative and error flows**
- **A1 — Nothing in that week**: nothing is sent.

**Postconditions**
- At most one per week on each device, with its inbox entry on that device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| enabled | boolean | yes | — | on | BR-NOT-002 |
| time | time | yes | 00:00–23:59, any minute | 09:00 | BR-NOT-005 |

**Acceptance criteria**

- **AC-NOT-011-01 — The week that ended (BR-NOT-012)**
  Given expenses of 200,000 in "Groceries" and 50,000 in "Transport" from Monday 2026-03-02 to Sunday 2026-03-08, 312,500 the week before, and 3 payments due from 2026-03-09 to 2026-03-15
  When 09:00 of Monday 2026-03-09 arrives
  Then one notification says that 250,000 were spent, 20 % less than the week before, most of it in "Groceries", and that 3 payments are due this week
- **AC-NOT-011-02 — Only what can be told (BR-NOT-012)**
  Given only an income in the week that ended, or an expense of 10,000 without expenses the week before and no payment due
  When 09:00 of that Monday arrives
  Then the summary says that nothing was spent, or the 10,000 and its category without comparing, and does not mention payments; and a week with neither income nor expenses has no summary
- **AC-NOT-011-03 — Hidden amounts (BR-SET-002)**
  Given the summary of AC-NOT-011-01 with hide amounts on
  When it comes
  Then it tells neither the amount nor the percentage
- **AC-NOT-011-04 — Its own time, and once (BR-NOT-005)**
  Given the time of the summary at 07:30
  When Monday goes by
  Then it comes once, at 07:30, and not at 09:00 nor on Tuesday; with the type turned off it does not come
- **AC-NOT-011-05 — The transactions of that week**
  Given the summary of AC-NOT-011-01, and a history that the user had filtered by the last 7 days
  When the user opens it on Wednesday 2026-03-11 and goes back
  Then they saw the transactions from 2026-03-02 to 2026-03-08, and the history has the last 7 days again

**Edge cases**
- A transaction that is recorded, edited or deleted later does not change a summary that already came.
- The week is the one of the time zone of the device; it always starts on Monday, whatever day the month of the user starts.
- With two devices, each one tells it with what it knows.

**Assumptions**
- The day, the time and what it says are a proposal of the team.

**Traceability:** FR-NOT-011 · BR-NOT-002, BR-NOT-005, BR-NOT-006, BR-NOT-010, BR-NOT-012, BR-STA-001, BR-STA-002, BR-STA-003, BR-SET-002 · DEC-318
