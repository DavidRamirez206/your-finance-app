# WAR — Warranties: specification

> Detailed specification of the warranties domain.
> Requirements: `../01-elicitation/domains/war-warranties.md`.

## 1. Overview

A warranty is attached to an expense: a period in months, an optional product name, the store (the
expense's payee); warranties carry no photos (DEC-060). The warranties list shows what is still covered and reminds
the user before coverage ends.

Depends on: TRX (expenses), CPT (store), NOT.

## 2. Entities

### Warranty (attributes of an expense)

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| warrantyMonths | Period | integer | no | none or 1–120 (BR-WAR-001) | none | user |
| product | Product covered | text | no | ≤ 30 | the expense's note | user |
| expiryDate | End of coverage | date | derived | BR-WAR-002 | — | system |
| reminderSent | Expiry reminder sent | boolean | yes | — | false | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Active: warranty set
    Active --> Expired: today > expiry date
```

## 4. Domain invariants

- BR-WAR-001 — Only expenses carry warranties.
- BR-WAR-002 — Expiry = expense date + months.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| WarrantyExpiring | 30 days before expiry | NOT (warranties type) |

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-WAR-001 — Warranty period on an expense

**Description:** None or 1–120 months on an expense.

**Actor:** user · **Trigger:** setting the warranty on an expense

**Preconditions**
- The transaction is an expense.

**Main flow**
1. The user picks none or a number of months (BR-WAR-001).

**Alternative and error flows**
- **A1 — Out of range** (BR-WAR-001): rejected.

**Postconditions**
- With months set, the expense appears in the warranties list.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| warrantyMonths | integer | no | none, 1–120 | none | BR-WAR-001 |

**Acceptance criteria**

- **AC-WAR-001-01 — Range (BR-WAR-001)**
  Given an expense
  When the user sets 0, 121 and 24 months in turn
  Then 0 and 121 are rejected and 24 is accepted
- **AC-WAR-001-02 — Expenses only (BR-WAR-001)**
  Given a transfer
  When the user opens its details
  Then no warranty is offered

**Edge cases**
- Older expenses: the warranty can be changed only while the expense is the latest of its account (BR-TRX-011).

**Traceability:** FR-WAR-001 · BR-WAR-001 · DEC-056 · SRC L118

### FR-WAR-002 — Warranties list

**Description:** Expenses with warranty, expiry, time left and status.

**Actor:** user · **Trigger:** opening warranties

**Preconditions**
- None.

**Main flow**
1. The system lists non-deleted expenses with a warranty: product, store, amount, purchase date, expiry date (BR-WAR-002), days left and status; active first by soonest expiry, then expired.

**Alternative and error flows**
- **A1 — None**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-WAR-002 |

**Acceptance criteria**

- **AC-WAR-002-01 — Expiry date (BR-WAR-002)**
  Given an expense of 2026-01-31 with 1-month warranty
  When the list is shown
  Then its expiry date is 2026-02-28
- **AC-WAR-002-02 — Status (BR-WAR-002)**
  Given today 2026-03-10 and warranties expiring 2026-03-10 and 2026-03-09
  When the list is shown
  Then the first is active and the second expired
- **AC-WAR-002-03 — Order (BR-WAR-002)**
  Given active warranties expiring 2026-12-01 and 2026-05-01, and one expired
  When the list is shown
  Then the order is 2026-05-01, 2026-12-01, then the expired one

**Edge cases**
- Deleting the expense removes the warranty from the list.

**Traceability:** FR-WAR-002 · BR-WAR-002 · DEC-016, DEC-056 · SRC L265

### FR-WAR-003 — Expiry reminder

**Description:** One reminder 30 days before expiry.

**Actor:** system · **Trigger:** daily check

**Preconditions**
- Warranties notification type on.

**Main flow**
1. At the user's chosen time of the warranties type (09:00 by default), when today ≥ expiry date − 30 days, today ≤ expiry date and no reminder was sent, the system notifies (BR-WAR-003, DEC-152).

**Alternative and error flows**
- None.

**Postconditions**
- reminderSent is true.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-WAR-003 |

**Acceptance criteria**

- **AC-WAR-003-01 — Thirty days before (BR-WAR-003)**
  Given a warranty expiring 2026-06-30
  When 2026-05-31 starts
  Then the user is notified once
- **AC-WAR-003-02 — Short warranty (BR-WAR-003, DEC-152)**
  Given today 2026-03-10 at 15:00, the warranties time at 09:00, and a warranty set to expire 2026-03-25
  When it is saved
  Then nothing is sent that day, and the reminder is sent once at 09:00 on 2026-03-11

**Edge cases**
- Changing the months re-arms the reminder.

**Traceability:** FR-WAR-003 · BR-WAR-003 · DEC-016, DEC-056, DEC-152

### FR-WAR-004 — Proof of purchase

Withdrawn (DEC-060): warranties carry no photos.

### FR-WAR-005 — Product and store

**Description:** Product name and store shown with the warranty.

**Actor:** user · **Trigger:** setting the product

**Preconditions**
- The expense has a warranty.

**Main flow**
1. The product defaults to the expense's note and can be edited (≤ 30 characters); the store is the expense's payee.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| product | text | no | ≤ 30 | the note | — |

**Acceptance criteria**

- **AC-WAR-005-01 — Defaults**
  Given an expense with note "Blender" and payee "Home Store"
  When a 12-month warranty is set
  Then the list shows product "Blender" and store "Home Store"

**Edge cases**
- Without payee the store is empty.

**Traceability:** FR-WAR-005 · DEC-016, DEC-056
