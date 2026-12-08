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
| reminderTimes | Time of each reminder type | time per type | yes | BR-NOT-005: 00:00–23:45, steps of 15 minutes | planned payments 09:00, app usage reminder 20:00 | user |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Unread: delivered
    Unread --> Read: opened or "mark all as read"
```

## 4. Domain invariants

- BR-NOT-002 — A type turned off produces neither push nor inbox entry.

## 5. Events and notifications

Consumes: MinimumBalanceReached, MaximumBalanceReached (ACC); BudgetAtRisk, BudgetExceeded (BUD);
ReminderDue (PLN); DebtOverdue (DBT); GoalReached (GOL); UploadFailed (XCT); sharing events (SHP, GRP);
warranty reminders (WAR).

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

**Description:** Each type can be turned on or off; each reminder type has its time.

**Actor:** user · **Trigger:** notification settings

**Preconditions**
- None.

**Main flow**
1. The system lists the types of BR-NOT-001 with their state; the user toggles them; the system stores them in the profile.
2. For each reminder type (planned payments, app usage reminder) the system shows its time; the user can change it (BR-NOT-005).

**Alternative and error flows**
- **A1 — Time not in steps of 15 minutes** (BR-NOT-005): not saved.

**Postconditions**
- Delivery follows BR-NOT-002; reminders arrive at their type's time.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| enabledTypes | set | yes | BR-NOT-001 | all on | BR-NOT-001, BR-NOT-002 |
| reminderTime | time | per reminder type | 00:00–23:45, steps of 15 minutes | 09:00 planned payments, 20:00 app usage reminder | BR-NOT-005 |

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
  Then planned payments show 09:00 and the app usage reminder shows 20:00
- **AC-NOT-003-04 — Time in steps of 15 minutes (BR-NOT-005)**
  Given the planned-payment reminder time
  When the user sets 07:30
  Then it is saved; and when the user sets 07:40, it is not saved

**Edge cases**
- Per-item settings still apply when the type is on (BR-NOT-002).

**Traceability:** FR-NOT-003 · BR-NOT-001, BR-NOT-002, BR-NOT-005 · DEC-085 · SRC L176-178, L424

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

**Actor:** system · **Trigger:** the app usage reminder time each day, in the user's time zone (BR-NOT-005)

**Preconditions**
- App usage reminder type on.

**Main flow**
1. At the app usage reminder time (20:00 by default), if the user recorded no transaction that day, the system sends one reminder (BR-NOT-003).

**Alternative and error flows**
- None.

**Postconditions**
- At most one per day.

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
- Transactions recorded offline that day count.

**Traceability:** FR-NOT-005 · BR-NOT-003 · DEC-055 · SRC L178
