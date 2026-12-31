# STK — Streaks

> Requirements catalog for the streaks domain.
> Source: decisions of the product owner (DEC-111); the client meeting notes do not cover it.

## Scope

The personal streak of each user, for using the app, validated by the server. The chat streak was
withdrawn with the chat (DEC-217).

## Functional requirements

### FR-STK-001 — Personal streak

- **Statement:** The system shall show the user's current and best personal streak.
- **Source:** DEC-111
- **Status:** confirmed
- **Rules:** BR-STK-001, BR-STK-003

### FR-STK-002 — Chat streak

- **Statement:** The system shall show two friends their current chat streak in their one-to-one chat.
- **Source:** DEC-111
- **Status:** withdrawn
- **Reason:** DEC-217: the app has no chat.
- **Rules:** BR-STK-002, BR-STK-003

### FR-STK-003 — Celebrate the streak

- **Statement:** The system shall celebrate, once on each device, each day that counts for the personal streak, and tell the user how far the next special day is.
- **Source:** DEC-317
- **Status:** confirmed
- **Depends on:** FR-STK-001
- **Rules:** BR-STK-001, BR-STK-004
- **Screen notes:** UI-STK-001, UI-STK-002

## Business rules

### BR-STK-001 — Personal streak days

- **Rule:** A day counts when the app tells the server of a real opening that day: in the foreground, signed in and, when the PIN or fingerprint lock is on, after unlocking (DEC-158). The background safety sync, change notices, scheduled work and any other call made in the background never count. The day is the server's date in the time zone of the user's profile when the server receives the opening, and it stays as recorded if the zone changes later. An opening without a connection counts when the connection comes while the app is still in the foreground, on the day the server receives it. The current streak is the number of consecutive counted days that ends today, or yesterday when today has not counted yet; a day without counting restarts it at 0. The best streak is the longest run ever. Both numbers are part of the public profile (BR-SOC-002); which days counted is never shown to others.
- **On violation:** —
- **Source:** DEC-111, DEC-127, DEC-158
- **Status:** confirmed
- **Applies to:** FR-STK-001

### BR-STK-002 — Chat streak days

- **Rule:** For a pair of friends, a day counts when both sent at least one message in their one-to-one chat that day, by the server's arrival time, in the Bogotá time zone; a message written offline counts on the day it reaches the server. A message deleted later still counts; edits never count (DEC-158). Current streak as in BR-STK-001; if one of them does not write on a day, it is lost. Ending the friendship or a block ends it, and a new friendship starts from zero. Only the two see it. Group and membership chats count for no streak.
- **On violation:** —
- **Source:** DEC-111, DEC-158
- **Status:** withdrawn
- **Reason:** DEC-217: the app has no chat.
- **Applies to:** FR-STK-002

### BR-STK-003 — Computed when asked

- **Rule:** Streaks are computed when they are read, from the recorded days; no scheduled job walks them.
- **On violation:** —
- **Source:** DEC-111
- **Status:** confirmed
- **Applies to:** FR-STK-001, FR-STK-002

### BR-STK-004 — Special days

- **Rule:** The special days of a streak are 3, 7, 14, 30 and 50, each multiple of 100 and each multiple of 365. The next special day of a streak is the smallest one above its current number.
- **On violation:** —
- **Source:** DEC-317
- **Status:** confirmed
- **Applies to:** FR-STK-003

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-111 | Streaks use the server's time, never the device's. | integrity |
