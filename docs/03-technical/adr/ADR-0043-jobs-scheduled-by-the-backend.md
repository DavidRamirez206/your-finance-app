# ADR-0043 — The backend runs its own scheduled jobs

- **Status:** proposed
- **Date:** 2026-12-30
- **Deciders:** product owner

## Context

The scheduled notifications (BR-NOT-006), the pace of the budgets, the end of the challenges and the next
occurrences of the planned payments were done only when someone outside called `/internal/jobs/hourly` and
`/internal/jobs/daily` (ADR-0023). Nothing called them in the hosted service, so no reminder ever arrived. An
hourly call would not be enough either: a reminder now comes at any minute (DEC-311).

ADR-0038 already runs the exchange rates inside the backend, and its instance on Render is always awake (ADR-0040).

## Decision drivers

- DEC-311, BR-NOT-005: in the minute that the user chose.
- Nothing asks at intervals whether there is something to do (product owner, 2026-12-30), as in the synchronization
  (ADR-0029).
- Nothing to set up outside, which is what was forgotten.
- A restart, a deployment or a failure must neither lose a reminder nor send it twice.
- Zero cost during the beta.

## Options considered

### Option 1 — One timer per job inside the backend, set for the next moment with something to do

- The same on a developer machine and in the hosted service, and no secret kept elsewhere.
- Between two moments it does nothing: with everyone in one time zone and the default times, it wakes up four times a
  day.
- The timer has to be set again when someone chooses another time, which the backend knows because it stores it.
- With several instances each one would have its timers. They are idempotent, so it only costs queries.

### Option 2 — A task inside the backend that runs every minute

- Nothing to set again.
- 1,440 queries a day, almost all of them to find nothing. It was built first and discarded.

### Option 3 — An outside scheduler that calls every minute

- No new code.
- One more service to configure, and it fails in silence: it is how the reminders were lost.
- 43,200 calls a month, and a free scheduler does not promise the minute.

### Option 4 — `pg_cron` in the database

- Exact and always there.
- The texts, the preferences and the push are in the backend: the database would have to call it.

## Decision

Option 1.

| Timer | Goes off | Does |
|---|---|---|
| Reminders | when it starts, and at each moment that some user chose: the times of their types in their time zone, and the own times of the planned payments on the days they remind | the scheduled notifications whose moment came since the last run |
| New day | 3 minutes after starting, and when a day begins in the time zone of some user or in UTC | the alerts of budgets that change as the days pass (FR-BUD-006), the challenges that ended (FR-GOL-011) and the horizon of planned payments (ADR-0024) |

- After each run the timer is set for the next moment. When a user changes a time or a planned payment, signs up, or
  their phone changes time zone, it is brought forward if the new moment comes before (`ReminderTimesChanged`, after the
  change is stored).
- Until when the reminders were sent is kept in `app.job_run`. The next run goes on from there, so a restart misses
  nothing. The first run ever has nothing behind it: it does not send at once what was due before.
- What a day that ended had to say about "today" is not true any more, so it is not sent later. Only the last ten
  minutes of the day before are still sent after midnight. An overdue debt and a warranty are not lost: they are told
  the next day.
- A run that failed is done again after 1, 2, 4 and 8 minutes, and every 15 from then on: a database that is down is not
  asked over and over. The reminders of a user that keep failing are given up after 5 minutes. The key of each
  notification (BR-NOT-010) keeps it from being sent twice.
- Each timer on its own, with a pool of three threads: one that fails or takes long does not stop the other.
- `YFA_JOBS_SCHEDULE_ENABLED=false` turns them off, for tests: `scripts/local-server.sh start --fake` starts without them.
- The endpoints of ADR-0023 stay for running a job by hand.

## Consequences

- **Positive:** reminders arrive without configuring anything; the same behavior everywhere.
- **Negative / trade-offs:** if the instance stops for hours, the reminders of that time that were for a day that ended
  are lost on the server; the phone raises them by itself (ADR-0044). A time chosen through one instance does not move
  the timer of another, which happens only while a deployment replaces it; that one sets its timer again at its next
  moment.
- **Follow-up work:** with more than one instance for good, one lock per job so that only one runs it, and the change of
  a time told to all of them.
