# ADR-0044 — The phone raises its own notifications too

- **Status:** proposed
- **Date:** 2026-12-30
- **Deciders:** product owner

## Context

ADR-0012 left every notification to the server: its reminders are only a push, so a phone without a connection gets
none, and an alert about something recorded offline comes when it is uploaded. The product owner asked for the
notifications to work also in the app, because the phone may be offline (DEC-313).

ADR-0012 discarded local notifications because each device would repeat them and because they get stale when the data
changes elsewhere. Both have an answer now: the notification has the same identity wherever it is raised (BR-NOT-010),
and every change that arrives is looked at again.

## Decision drivers

- FR-NOT-009, BR-NOT-010: without a connection, and never twice.
- BR-NOT-005: in the minute that the user chose, as an alarm.
- Nothing asks at intervals (DEC-315): neither the server, nor the phone about its data or its permission.
- FR-NOT-008: the app knows at every moment whether what it raises would be seen.
- Google Play: `USE_EXACT_ALARM` is only for alarm clocks and calendars.

## Options considered

### Option 1 — The server and each phone, with the same identity

- It comes without a connection, and also to a phone that lost its data or where the user just signed in.
- Whoever is second finds it there: one entry, shown once.
- The same thing is decided in two places. What decides it lives in the shared `rules`, with one set of tests.

### Option 2 — Only the phone

- One place, and it works offline.
- What others do (shared things, joint accounts, friends) is only known by the server. A second phone would learn of
  what was recorded in the first one when it synchronizes.

### Option 3 — Only the server, as until now

- Nothing new to build.
- Nothing arrives offline, which is what was asked for.

### Option 4 — A periodic task in the phone

- It survives restarts by itself.
- At least 15 minutes apart, at the moment the phone wants, waking up to find nothing: it is asking at intervals.

## Decision

Option 1.

**Reminders** (planned payments, overdue debts, warranties, app usage, weekly summary)

- One alarm of the phone (`AlarmManager`), always for the next moment with something to tell. When it goes off, the app
  tells what is due and sets the next one. Between two of them it does nothing.
- The next moment is worked out again only when something that changes it does: the data (Room says when a table is
  written), the preferences, the clock, the time zone, a restart of the phone or an update of the app, which lose the
  alarm.
- Until when it looked is kept in the database. What came due while the phone was off is told when it is turned on, if
  it is still the same day; an overdue debt and a warranty are told days later too. The first time it only notes the
  moment: what was due before is not told at once.
- Exact alarms are something the user allows on Android 12 and later (`SCHEDULE_EXACT_ALARM`). Without it the phone
  chooses the moment in the 10 minutes after. The app asks for it at each entry, and what has a time cannot be set until
  it is allowed (DEC-329).
- A reminder that the user postpones (BR-NOT-013) keeps the moment at which it comes again next to what the phone
  remembers of it, and enters the same alarm. It belongs to that phone: the server and the other phones do not know it.
- The weekly summary (BR-NOT-012) is only of the phone, as the one of changes not uploaded: its figures are computed on
  the device (ADR-0014). The server keeps only whether its type is on and its time.
- The streak that the app usage reminder names is the last one that the server answered to this phone (DEC-317).

**Alerts** (balances, budgets, goals)

- After each change of the local data the app looks at every alert that is on, and at whether each goal has half and all of its target. The one that starts to hold is told with
  the identity of the change that caused it, which is waiting to be uploaded.
- With a connection the change is uploaded at once and the server tells it. A look that finds no change waiting only
  notes how each alert stands.
- Alerts of joint accounts, and everything about other people, are left to the server.

**One notification**

- The id is a UUID made from the user and a key of what it tells (`NotificationKeys`), the same on both sides. The phone
  remembers for 60 days what it raised, so what was cleared does not come back.
- A push is a data message of high priority with its texts, so it is always the app that shows it, after looking whether
  it already did. A message shown by the system could not be compared.
- The phone writes the entry in its inbox when it raises it. The download of the server's brings the same one.

**What the phone allows**

- Four channels: reminders, alerts, other people and daily record. The user can silence one in the phone and keep the
  others. The first two appear over the screen.
- The permission and the channels are read when the user enters the app and when the phone tells that they changed.
- A phone where the app is restricted in the background (`isBackgroundRestricted`) keeps its alarms until it is opened. It is
  read when the user enters the app, and the notification settings say it and lead to the page of the app in the phone.
- What was raised today while the phone did not allow it stays in the inbox, and is shown when it is allowed.

## Consequences

- **Positive:** reminders and alerts without a connection; no second copy; the texts are the same on both sides.
- **Negative / trade-offs:** some makers close apps in the background and stop their alarms until the app is opened
  again; there the push of the server still arrives. A wrong clock on the phone moves its reminders. An app that the user
  forced to stop shows nothing until it is opened, which is how Android works.
  For the makers that do it without telling the app, the notification settings always say where to allow it (DEC-316).
- **Follow-up work:** ask the beta testers which phones miss alarms.

## Amends

- ADR-0012: option 2 is no longer discarded, it completes option 1; every visible push is a data message.
