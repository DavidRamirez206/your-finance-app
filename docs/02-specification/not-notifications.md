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
| reminderTimes | Time of each scheduled type | time per type | yes | BR-NOT-005: any minute, 00:00–23:59; BR-NOT-006: scheduled types only | planned payments, overdue debts and warranties 09:00, app usage reminder 20:00 | user |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Unread: delivered
    Unread --> Read: opened or "mark all as read"
```

## 4. Domain invariants

- BR-NOT-002 — A type turned off produces neither push nor inbox entry.
- BR-NOT-010 — A notification that the server and a device can both raise is one: one inbox entry, shown once on each device.
- BR-NOT-006 — Scheduled types (planned payments, app usage reminder, warranties, debts) are sent at the user's chosen time in the user's time zone, never twice for the same type, local date and item. Event types (accounts, budgets, goals, sharing, unsynced transactions) are sent when their fact happens, once per crossing; turning one on while its condition holds leaves it fired without notifying.

## 5. Events and notifications

Consumes: MinimumBalanceReached, MaximumBalanceReached (ACC); BudgetAtRisk, BudgetExceeded (BUD);
ReminderDue (PLN); DebtOverdue (DBT); GoalReached (GOL); UploadFailed (XCT); sharing events (SHP, GRP);
warranty reminders (WAR).

| Timing (BR-NOT-006) | Types | When |
|---|---|---|
| scheduled | planned payments, app usage reminder, warranties, debts | in the minute of the user's chosen time of that local day, or as soon as they can be sent that same day (BR-NOT-005) |
| event | accounts, budgets, goals, sharing, unsynced transactions | when the condition becomes true, once per crossing |

The unsynced-transactions notification is raised on the device, which is the only party that knows an
upload stopped; its inbox entry exists only on that device.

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

**Edge cases**
- None.

**Assumptions**
- Push delivery is a team proposal.

**Traceability:** FR-NOT-004 · BR-NOT-002 · DEC-041 · SRC L174-178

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

**Edge cases**
- Transactions recorded offline that day count once they are uploaded; one uploaded after the reminder time does not undo a reminder already sent.
- A transaction recorded and later deleted that day counts: it was recorded (BR-NOT-007).
- What another member records in a joint account does not count: the user recorded nothing (BR-NOT-003).
- A reminder that could not be sent during the day is not sent the next one.

**Assumptions**
- BR-NOT-007: deleted transactions count as recorded (product owner, pending the client).

**Traceability:** FR-NOT-005 · BR-NOT-003, BR-NOT-005, BR-NOT-006, BR-NOT-007, BR-NOT-010, BR-NOT-011 · DEC-055, DEC-085, DEC-086, DEC-311, DEC-312 · SRC L178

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

**Actor:** user, system · **Trigger:** opening the notification preferences, or coming back to them

**Main flow**
1. The system checks whether the device lets the app show notifications: the permission of the app and the category its notifications belong to.
2. If either is blocked, the system says that notifications are only seen inside the app and gives access to the device setting that allows them.
3. When the user comes back, the system checks again.

**Alternative and error flows**
- **A1 — The device setting cannot be opened**: the user is told.

**Postconditions**
- The state of each type (FR-NOT-003) does not change; the inbox keeps receiving every notification (FR-NOT-001).

**Acceptance criteria**

- **AC-NOT-008-01 — Blocked, it is said**
  Given a device that blocks the notifications of the app, or their category
  When the notification preferences open
  Then the user is told, with access to the device setting
- **AC-NOT-008-02 — Allowed afterwards**
  Given the notice of AC-NOT-008-01
  When the user allows the notifications in the device setting and comes back
  Then the notice is gone and no preference has changed
- **AC-NOT-008-03 — Allowed, nothing is said**
  Given a device that allows the notifications of the app
  When the notification preferences open
  Then there is no notice

**Traceability:** FR-NOT-008 · FR-NOT-001, FR-NOT-003, FR-NOT-004 · DEC-292
