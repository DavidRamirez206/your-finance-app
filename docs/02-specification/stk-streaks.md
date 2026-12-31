# STK — Streaks: specification

> Detailed specification of the streaks domain.
> Requirements: `../01-elicitation/domains/stk-streaks.md`.

## 1. Overview

The personal streak counts consecutive days on which the user's app reached the server. The
server's clock decides; it is computed when read. Each day that counts is celebrated once on each
device.

Depends on: AUT (profile time zone), SOC.

## 2. Functional requirements

### FR-STK-001 — Personal streak

**Actor:** system · **Trigger:** the app tells the server of a real opening (DEC-158); reading a profile

**Main flow**
1. The app, in the foreground, signed in and unlocked, tells the server it was opened; the server records that day in the profile's time zone, once per day.
2. Reading the streak computes current and best from the recorded days (BR-STK-001, BR-STK-003).

**Acceptance criteria**

- **AC-STK-001-01 — Days in a row (BR-STK-001)**
  Given Ana's app reached the server on 1, 2 and 3 March (America/Bogota)
  When her streak is read on 3 March
  Then current is 3
- **AC-STK-001-02 — Today still open (BR-STK-001)**
  Given the same days
  When it is read on 4 March at 08:00 before her app reaches the server
  Then current is still 3
- **AC-STK-001-03 — A missing day restarts (BR-STK-001)**
  Given days 1, 2 and 3 March and none on 4 March
  When it is read on 5 March before any call
  Then current is 0 and best is 3
- **AC-STK-001-04 — Offline does not count (BR-STK-001)**
  Given Ana opens the app on 4 March without a connection only
  When it is read on 5 March
  Then 4 March did not count
- **AC-STK-001-05 — Server time and profile zone (BR-STK-001)**
  Given Ana's profile zone America/Bogota and a call at 02:00 UTC on 5 March with the phone set to 6 March
  When the day is recorded
  Then it is 4 March
- **AC-STK-001-06 — Only a real opening counts (DEC-158)**
  Given Ana did not open the app on 4 March, while the safety sync, change notices and scheduled work reached the server
  When her streak is read on 5 March
  Then 4 March did not count; with the PIN lock on, an opening counts only after unlocking
- **AC-STK-001-07 — A new time zone keeps the days counted (DEC-158)**
  Given Ana counted 1 and 2 March in America/Bogota
  When she changes her profile to Europe/Madrid and opens the app
  Then 1 and 2 March stay counted and the new day is the Madrid date
- **AC-STK-001-08 — The connection comes while open (DEC-158)**
  Given Ana opens the app on 4 March without a connection
  When the connection comes while the app is still in the foreground
  Then 4 March counts; had she left the app before, it would not

**Traceability:** FR-STK-001 · BR-STK-001, BR-STK-003 · DEC-111

### FR-STK-003 — Celebrate the streak

**Description:** The user sees that the day counted, how many days in a row they have and how far the next special day is.

**Actor:** system, user · **Trigger:** the answer of the server to an opening (FR-STK-001); the user asks to see the streak

**Preconditions**
- A user is signed in and, with the app lock on, has unlocked it.

**Main flow**
1. The server answers the opening with the current streak, the best one and the day that counted. The device keeps them.
2. If that day was not celebrated on the device, the celebration waits until the user sees the home with its figures and nothing on it waits for an answer.
3. The system shows the number of the day before turning into the new one, tells the days in a row and how many are left to the next special day (BR-STK-004).
4. The device remembers that the day was celebrated.

**Alternative and error flows**
- **A1 — The user leaves the home before the number turns**: the day is celebrated the next time they see the home that day.
- **A2 — A special day (BR-STK-004)**: the streak is celebrated on the whole screen; it ends by itself or when the user closes it.
- **A3 — The server does not answer the opening**: with the app open, it is told again after 5 seconds and, each time it fails, after 15, 45 and 120 more; after that, with the next signal of BR-STK-001 or when the connection comes back.
- **A4 — The day changes with the app open**: the opening of the new day is told when it starts.
- **A5 — Without a connection**: the system shows the last streak the device knows, or 0 when its last day is before yesterday. Nothing is celebrated.
- **A6 — The user asks to see the streak**: the system shows the current and the best one, how many days are left to the next special day and how the streak is kept or, when today has not counted, that it needs a connection.

**Postconditions**
- The day is celebrated once on the device. Another device of the same user celebrates it on its own.
- The app does not call the server about the streak again until the next day.

**Data and validations**

| Data | Type | Source | Kept on the device |
|---|---|---|---|
| Current streak, best streak | integer, 0 or more | server (BR-STK-003) | yes |
| Day that counted | date in the time zone of the profile | server | yes |
| Last day celebrated | date | device | yes |

**Acceptance criteria**

- **AC-STK-003-01 — Once a day**
  Given Ana's current streak is 4 and today has not counted
  When she opens the app, sees the home, leaves and opens it again the same day
  Then she is told once that she has 5 days in a row and that 2 more days reach 7
- **AC-STK-003-02 — The first day after a lost streak**
  Given Ana's best streak is 5 and her current one is 0
  When she opens the app and today counts
  Then her streak of 1 is celebrated
- **AC-STK-003-03 — It waits until it can be seen**
  Given today counted while Ana was on another screen, or while the question of the notifications (FR-NOT-008) waited for her
  When she goes to the home, or closes the question
  Then the day is celebrated then; and if she leaves the home before the number turns, it is celebrated the next time
- **AC-STK-003-04 — Special days (BR-STK-004)**
  Given streaks of 7, 8, 100 and 365 days
  When each one is reached
  Then 7, 100 and 365 are celebrated on the whole screen, and 8 is not; the next special days are 14, 14, 200 and 400
- **AC-STK-003-05 — The server does not answer**
  Given the opening of Ana got no answer
  When she keeps the app open
  Then it is told again 5 seconds later, then 15, 45 and 120 seconds after each new failure, and no more until the connection comes back or she enters again
- **AC-STK-003-06 — The day changes with the app open**
  Given today counted and Ana has the app open at 23:59
  When 00:00 passes
  Then the new day counts, and between both the app did not call the server about the streak
- **AC-STK-003-07 — Lost without a connection**
  Given a device without a connection that knows a streak of 5 days, with 9 as the best
  When Ana opens the app one day after the last day that counted, and two days after it
  Then the streak shown is 5 the first time and 0 the second one, with 9 as the best
- **AC-STK-003-08 — Seen on request**
  Given Ana's current streak is 5 and her best one 9
  When she asks to see it
  Then she sees both and that 2 more days reach 7; and, if today has not counted, that it needs a connection

**Edge cases**
- The user signs out: the device forgets the streak and what it celebrated. An answer that arrives after that is dropped.
- The celebration of a day that was never seen is not shown on the next day: the new day has its own.
- The device and the profile are in different time zones: the day that counts, and is celebrated, is the one of the server; while both dates differ, each visit is told.

**Traceability:** FR-STK-003 · FR-STK-001, BR-STK-001, BR-STK-003, BR-STK-004 · DEC-158, DEC-162, DEC-315, DEC-317

### FR-STK-002 — Chat streak

Withdrawn (DEC-217): the app has no chat. Its acceptance criteria are not reused.
