# STK — Streaks: specification

> Detailed specification of the streaks domain.
> Requirements: `../01-elicitation/domains/stk-streaks.md`.

## 1. Overview

The personal streak counts consecutive days on which the user's app reached the server; the chat
streak counts consecutive days on which two friends both wrote to each other. The server's clock
decides; both are computed when read.

Depends on: AUT (profile time zone), CHT, SOC.

## 2. Functional requirements

### FR-STK-001 — Personal streak

**Actor:** system · **Trigger:** any signed-in call of the app to the server; reading a profile

**Main flow**
1. The server records the day of the call in the profile's time zone, once per day.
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

**Traceability:** FR-STK-001 · BR-STK-001, BR-STK-003 · DEC-111

### FR-STK-002 — Chat streak

**Actor:** system · **Trigger:** a message reaches the server; reading a one-to-one chat

**Main flow**
1. The server records, per author, the Bogotá day of each one-to-one message.
2. Reading the chat computes the pair's streak (BR-STK-002).

**Acceptance criteria**

- **AC-STK-002-01 — Both wrote (BR-STK-002)**
  Given Ana and Luis both wrote on 1 and 2 March (Bogotá)
  When their streak is read on 2 March
  Then it is 2
- **AC-STK-002-02 — One did not write (BR-STK-002)**
  Given both wrote on 1 March and only Ana on 2 March
  When it is read on 3 March before any message
  Then it is 0
- **AC-STK-002-03 — Only the two see it (BR-STK-002)**
  Given Ana and Luis have a streak of 7
  When Marta opens Ana's profile
  Then she does not see it
- **AC-STK-002-04 — Group chats do not count (BR-STK-002)**
  Given Ana and Luis wrote on 1 March only in the group chat "Trip"
  When their streak is read
  Then 1 March did not count
- **AC-STK-002-05 — Ends with the friendship (BR-STK-002)**
  Given a streak of 5
  When Luis removes Ana as a friend
  Then the streak is over

**Traceability:** FR-STK-002 · BR-STK-002, BR-STK-003 · DEC-111
