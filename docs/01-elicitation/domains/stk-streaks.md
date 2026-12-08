# STK — Streaks

> Requirements catalog for the streaks domain.
> Source: decisions of the product owner (DEC-111); the client meeting notes do not cover it.

## Scope

Two streaks validated by the server: the personal streak of each user, for using the app, and the
chat streak of each pair of friends.

## Functional requirements

### FR-STK-001 — Personal streak

- **Statement:** The system shall show the user's current and best personal streak.
- **Source:** DEC-111
- **Status:** confirmed
- **Rules:** BR-STK-001, BR-STK-003

### FR-STK-002 — Chat streak

- **Statement:** The system shall show two friends their current chat streak in their one-to-one chat.
- **Source:** DEC-111
- **Status:** confirmed
- **Rules:** BR-STK-002, BR-STK-003

## Business rules

### BR-STK-001 — Personal streak days

- **Rule:** A day counts when the app, signed in, reaches the server at least once that day, by the server's clock, in the time zone of the user's profile. Offline openings do not count. The current streak is the number of consecutive counted days that ends today, or yesterday when today has not counted yet; a day without counting restarts it at 0. The best streak is the longest run ever. Both numbers are part of the public profile (BR-SOC-002); which days counted is never shown to others.
- **On violation:** —
- **Source:** DEC-111
- **Status:** assumed
- **Assumption:** Keeping the streak alive until today ends ("or yesterday when today has not counted yet") is our reading of "if a day is missing, it restarts".
- **Applies to:** FR-STK-001

### BR-STK-002 — Chat streak days

- **Rule:** For a pair of friends, a day counts when both sent at least one message in their one-to-one chat that day, by the server's arrival time, in the Bogotá time zone. Current streak as in BR-STK-001; if one of them does not write on a day, it is lost. Ending the friendship ends it. Only the two see it. Group and membership chats count for no streak.
- **On violation:** —
- **Source:** DEC-111
- **Status:** confirmed
- **Applies to:** FR-STK-002

### BR-STK-003 — Computed when asked

- **Rule:** Streaks are computed when they are read, from the recorded days; no scheduled job walks them.
- **On violation:** —
- **Source:** DEC-111
- **Status:** confirmed
- **Applies to:** FR-STK-001, FR-STK-002

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-111 | Streaks use the server's time, never the device's. | integrity |
