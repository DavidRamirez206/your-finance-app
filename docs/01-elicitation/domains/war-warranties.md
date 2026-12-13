# WAR — Warranties

> Requirements catalog for the warranties domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Warranty periods on purchases and the warranties list. The source only gives the warranty months on a
transaction and a list (SRC L118, L265); the rest is a team proposal accepted in DEC-056.

## Functional requirements

### FR-WAR-001 — Warranty period on an expense

- **Statement:** The user can set the warranty period of an expense in months, or none.
- **Source:** SRC L118
- **Status:** confirmed
- **Rules:** BR-WAR-001
- **Screen notes:** UI-WAR-001

### FR-WAR-002 — Warranties list

- **Statement:** The user can see every expense with a warranty, with its expiry date, the time left and whether it is active or expired; active warranties first, soonest to expire first.
- **Source:** SRC L265; DEC-016, DEC-056
- **Status:** confirmed
- **Rules:** BR-WAR-002

### FR-WAR-003 — Expiry reminder

- **Statement:** The system shall remind the user before a warranty expires.
- **Source:** DEC-016, DEC-056
- **Status:** confirmed
- **Rules:** BR-WAR-003
- **Depends on:** FR-NOT-003

### FR-WAR-004 — Proof of purchase

- **Statement:** The user can attach up to 3 photos (receipt, invoice, product) to an expense with a warranty, and view them from the warranties list.
- **Source:** DEC-016, DEC-056
- **Status:** withdrawn
- **Reason:** Warranties do not carry photos (DEC-060).

### FR-WAR-005 — Product and store

- **Statement:** The user can name the product covered by a warranty; the store is the expense's payee when set.
- **Source:** DEC-016, DEC-056
- **Status:** confirmed

## Business rules

### BR-WAR-001 — Warranty months

- **Rule:** Warranty is "none" or 1 to 120 months; it applies only to expenses.
- **On violation:** The value is rejected.
- **Source:** SRC L118
- **Status:** confirmed
- **Applies to:** FR-TRX-009, FR-WAR-001

### BR-WAR-002 — Expiry and status

- **Rule:** Expiry date = expense date + warranty months (same day of the month, or the month's last day if it does not exist). Active while today ≤ expiry date; expired afterwards.
- **On violation:** —
- **Source:** DEC-016, DEC-056
- **Status:** confirmed
- **Applies to:** FR-WAR-002

### BR-WAR-003 — Reminder timing

- **Rule:** The user chooses one to three reminders, each 1 to 365 days before the expiry date and each equal to or fewer days than the one before; an equal one is the same reminder. The default is one reminder 30 days before (DEC-204). Each reminder is sent once, on its day or, if fewer days remain when the warranty is set, at the next chosen time; reminders whose day passed together are sent as one, the nearest. New months set the reminders up again. It uses the "warranties" notification type (BR-NOT-001), sent at the user's chosen time, 09:00 by default (DEC-152).
- **On violation:** a choice of no reminders, more than three, a value outside 1 to 365 days or a reminder with more days than the one before is refused and nothing changes.
- **Source:** DEC-016, DEC-056, DEC-152, DEC-204
- **Status:** confirmed
- **Applies to:** FR-WAR-003

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-016 | Attached photos are stored securely and count toward data deletion (photos withdrawn, DEC-060). | privacy, data |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-TRX-009 | Transactions | Warranty months on the expense. |
| FR-NOT-003 | Notifications | Expiry reminders. |
