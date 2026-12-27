# ADR-0024 — Occurrences of planned payments

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

A planned payment repeats by a recurrence that may never end (FR-PLN-007, BR-PLN-004, BR-PLN-005).
Each due date is an occurrence that the user confirms or skips (FR-PLN-005, FR-PLN-008), that sends
reminders (FR-PLN-006) and that appears among the upcoming items (FR-HOM, FR-TRX-016). The device works
offline (ADR-0007): it creates planned payments and confirms occurrences before the server knows them,
and the server creates the same occurrences when the commands arrive. Occurrences are rows of
`app.occurrence` with one row per planned payment and date (`occurrence_once_per_date`).

## Decision drivers

- FR-PLN-001, FR-PLN-003, FR-PLN-005, FR-PLN-007, FR-PLN-008; BR-PLN-004, BR-PLN-005, BR-PLN-009,
  BR-PLN-012.
- Offline first (ADR-0007): the device and the server must never create two occurrences for one date.
- Endless recurrences cannot be stored whole; reminders need rows to mark as sent.

## Options considered

### Option 1 — Rows up to a horizon, completed over time

- **Pros:** reminders, confirmation and the change feed work on plain rows; bounded storage.
- **Cons:** the horizon has to be completed; device and server must agree on the rows.

### Option 2 — Calculate occurrences when read, store only confirmed and skipped ones

- **Pros:** no horizon to maintain.
- **Cons:** every reader repeats the calculation; reminders and the change feed have no row to point
  to; harder to keep the device and the server in step.

## Decision

Accepted on 2026-12-07: Option 1.

- **Endless recurrences:** the occurrences due up to 12 months after today exist, at most 99 of them
  dated today or later. The horizon is completed when an occurrence is confirmed or skipped, and by the
  daily job of the server (`POST /internal/jobs/daily`). Completing also fills the gaps from today on, for the
  recurrences saved before DEC-257.
- **Recurrences with an end date or a number of occurrences:** occurrences exist up to their end, with
  the same 12-month and 99-occurrence limits.
- **One-time planned payments:** their single occurrence.
- **Deterministic ids:** the id of an occurrence is a name-based UUID (version 3) of
  `occurrence:<planned_payment_id>:<due date>`, calculated by the shared rules module
  (`OccurrenceIds`) in the backend and in the app, so the device offline and the server create the same
  row for the same date. Inserting an existing id does nothing.
- **Editing the recurrence** (or the payment date) removes only the pending occurrences dated today or
  later and creates those of the new schedule from today on; confirmed and skipped occurrences stay
  (BR-PLN-009). Other edits keep the occurrences.
- "Today" is the user's day when the command was recorded (its time and time zone); the daily job uses
  the UTC date.
- Installment plans keep their own rule (DEC-081): every installment is created with the plan. Their
  occurrence ids follow the same formula.

## Consequences

- **Positive:** the same rows on the device and on the server; reminders and the change feed need
  nothing special; completing the horizon twice creates nothing twice.
- **Negative / trade-offs:** a device that stays offline for months sees fewer future occurrences until
  it confirms or skips one, or downloads the server's; a daily recurrence shows 99 days ahead, not 12
  months.
- **Follow-up work:** reminders (FR-PLN-006) mark occurrences as sent on these rows.

## Implementation notes

- Rules: `rules/planned` (`PlannedPayments`, `Horizon`, `OccurrenceIds`, `PlannedConfirmation`).
- Backend: `planned/PlannedPaymentStore.extend`, called by the commands and by `PlannedPaymentsJob`.
- App: the same rules, called by the planned payment use cases.
