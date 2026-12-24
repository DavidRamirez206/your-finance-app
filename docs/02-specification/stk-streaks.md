# STK — Streaks: specification

> Detailed specification of the streaks domain.
> Requirements: `../01-elicitation/domains/stk-streaks.md`.

## 1. Overview

The personal streak counts consecutive days on which the user's app reached the server. The
server's clock decides; it is computed when read.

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

### FR-STK-002 — Chat streak

Withdrawn (DEC-217): the app has no chat. Its acceptance criteria are not reused.
