# GOL — Goals: specification

> Detailed specification of the goals domain.
> Requirements: `../01-elicitation/domains/gol-goals.md`.

## 1. Overview

A goal is a savings target with an amount, a currency and a desired date. Its progress comes from the
savings and general accounts and the pockets linked to it or, without any, from an amount the user maintains.

Depends on: ACC (savings and general accounts, pockets), CUR (conversion), NOT. Shown in HOM.

## 2. Entities

### Goal

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| name | Name | text | yes | 1–30 | — | user |
| description | Description | text | no | ≤ 500 | empty | user |
| targetAmount | Target | money | yes | 0.01–999,999,999.99 | — | user |
| currency | Currency | currency code | yes | user's currencies | local | user |
| manualSaved | Amount saved, when no account is linked | money | no | 0.00–999,999,999.99 | 0.00 | user |
| linkedAccounts | Savings and general accounts | references | no | savings or general type; each in at most one goal (BR-GOL-002) | none | user |
| desiredDate | Desired date | date | yes | > creation/edit day (BR-GOL-004) | — | user |
| color | Color | text | yes | `#RRGGBB` | — | user |
| icon | Icon | text | yes | app icon set | — | user |
| halfNotified | Half of the target passed: told, or not to be told any more (BR-GOL-010) | boolean | yes | — | false; true when created with half or more | system |
| reachedNotified | Reached notification sent | boolean | yes | — | false | system |

**Amount already saved** (BR-GOL-003): Σ linked balances converted with the latest rate when accounts
are linked; manualSaved otherwise.

## 3. States

```mermaid
stateDiagram-v2
    [*] --> InProgress: created
    InProgress --> Reached: saved ≥ target
    Reached --> InProgress: saved < target
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| InProgress | Reached | balance or manual amount change | saved ≥ target | notification once (FR-GOL-006) |
| Reached | InProgress | saved drops | — | none; the notification is not repeated |

## 4. Domain invariants

- BR-GOL-002 — An account belongs to at most one goal.
- BR-GOL-003 — With linked accounts the saved amount is always computed.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| GoalHalfway | first time saved ≥ half of the target without reaching it | NOT (goals type) |
| GoalReached | first time saved ≥ target | NOT (goals type) |

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-GOL-001 — Create a goal

**Description:** Target, currency, desired date, appearance and optional linked savings or general accounts.

**Actor:** user · **Trigger:** creating a goal

**Preconditions**
- None.

**Main flow**
1. The user fills the fields; linked accounts are chosen among unlinked savings and general accounts (BR-GOL-002).
2. The system validates (BR-GOL-001, BR-GOL-004), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Invalid field**: rejected.

**Postconditions**
- Progress is shown at once.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 | — | BR-GOL-001 |
| targetAmount | money | yes | 0.01–999,999,999.99 | — | BR-GOL-001 |
| currency | currency code | yes | user's | local | BR-GOL-001 |
| desiredDate | date | yes | > today | — | BR-GOL-004 |
| color, icon | — | yes | — | — | BR-GOL-001 |
| linkedAccounts | references | no | unlinked savings and general accounts | none | BR-GOL-002 |

**Acceptance criteria**

- **AC-GOL-001-01 — Create with linked account (BR-GOL-001, BR-GOL-002)**
  Given savings account "Trip fund" with 2,000,000.00 COP
  When the user creates "Japan trip", target 10,000,000.00 COP, desired 2027-06-30, linked to "Trip fund", and confirms
  Then "Japan trip" shows 2,000,000.00 saved (20%)
- **AC-GOL-001-02 — Only savings and general accounts (BR-GOL-002)**
  Given accounts "Trip fund" (savings), "Wallet" (general), "Checking", "Pocket money" (cash) and a credit card
  When the user links accounts
  Then only "Trip fund" and "Wallet" are offered
- **AC-GOL-001-03 — Account already linked (BR-GOL-002)**
  Given "Trip fund" linked to "Japan trip"
  When the user creates "Car" and links accounts
  Then "Trip fund" is not offered
- **AC-GOL-001-04 — Desired date (BR-GOL-004)**
  Given today 2026-03-10
  When the desired date is 2026-03-10
  Then it is rejected; 2026-03-11 is accepted
- **AC-GOL-001-05 — Confirmation (BR-XCT-010)**
  Given a goal filled in
  When the user declines the confirmation
  Then nothing is created
- **AC-GOL-001-06 — Saving in a pocket (BR-GOL-009)**
  Given "Nequi" with 500,000.00 and the pocket "Trip" with 200,000.00
  When the user links "Trip" to "Japan trip"
  Then the goal has 200,000.00 saved and follows the pocket; neither "Trip" nor the whole of "Nequi" can be linked to another goal, and "Trip" is not deleted while the goal saves in it
- **AC-GOL-001-07 — A whole general account (BR-GOL-002, DEC-330)**
  Given the general account "Wallet" with 300,000.00, without pockets that save for a goal, and "Japan trip" with a target of 1,000,000.00
  When the user links "Wallet" to "Japan trip" and then spends 50,000.00 from it
  Then the goal goes from 300,000.00 to 250,000.00 saved (25%), and the available money counts the 250,000.00

**Edge cases**
- Target 0.00 is rejected.

**Traceability:** FR-GOL-001 · BR-GOL-001, BR-GOL-002, BR-GOL-004, BR-GOL-009, BR-XCT-010 · DEC-025, DEC-253, DEC-330 · SRC L162-172

### FR-GOL-002 — List goals

**Description:** All goals with progress, or a welcome message.

**Actor:** user · **Trigger:** opening goals or the home's goals block

**Preconditions**
- None.

**Main flow**
1. The system lists goals by desired date, showing saved, target and percentage.

**Alternative and error flows**
- **A1 — None**: welcome message inviting to create one.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-GOL-002-01 — Welcome message**
  Given a user without goals
  When they open the goals block
  Then a welcome message invites them to create a goal
- **AC-GOL-002-02 — Ordered by desired date**
  Given goals due 2027-06-30 and 2026-12-31
  When the list opens
  Then the 2026-12-31 goal is first

**Edge cases**
- Reached goals stay listed, marked as reached.

**Traceability:** FR-GOL-002 · SRC L136, L263

### FR-GOL-003 — Goal progress

**Description:** Saved, left and percentage.

**Actor:** system · **Trigger:** balance change, rate refresh, manual amount change

**Preconditions**
- None.

**Main flow**
1. With linked accounts, saved = Σ balances converted to the goal currency with the latest rate (BR-GOL-003); without, saved = manualSaved.
2. The system shows saved, left (≥ 0) and percentage (may exceed 100%).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| manualSaved | money | no accounts linked | 0.00–999,999,999.99 | 0.00 | BR-GOL-003 |

**Acceptance criteria**

- **AC-GOL-003-01 — Linked accounts with conversion (BR-GOL-003)**
  Given a COP goal of 10,000,000.00 linked to "Trip fund" 2,000,000.00 COP and "USD savings" 500.00 USD, latest rate 4,000.00
  When progress is shown
  Then saved is 4,000,000.00 COP (40%)
- **AC-GOL-003-02 — Manual amount (BR-GOL-003)**
  Given a goal without linked accounts
  When the user sets the amount saved to 1,500,000.00 of 3,000,000.00
  Then progress is 50%
- **AC-GOL-003-03 — Manual amount not editable when linked (BR-GOL-003)**
  Given a goal with a linked account
  When the user tries to type the amount saved
  Then it is not editable
- **AC-GOL-003-04 — A linked account without a rate (BR-CUR-008)**
  Given a COP goal of 10,000,000.00 linked to "Trip fund" with 2,000,000.00 COP and to an account in EUR, a currency without any stored rate
  When progress is shown
  Then saved is 2,000,000.00 COP and the user is told that what is in EUR is missing

**Edge cases**
- Linking the first account replaces the manual amount; unlinking all returns to the last manual amount.
- An excluded-from-statistics savings account still counts for its goal.

**Traceability:** FR-GOL-003 · BR-GOL-003, BR-CUR-008 · DEC-025, DEC-047, DEC-051, DEC-321 · SRC L169

### FR-GOL-004 — Edit a goal

**Description:** Any field can change.

**Actor:** user · **Trigger:** editing

**Preconditions**
- None.

**Main flow**
1. The user changes fields; the system validates (BR-GOL-001, BR-GOL-002), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Invalid**: rejected.

**Postconditions**
- Progress recomputed.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| fields of FR-GOL-001 | — | — | same | current | BR-GOL-001, BR-GOL-002 |

**Acceptance criteria**

- **AC-GOL-004-01 — Change target (BR-GOL-001)**
  Given "Japan trip" at 4,000,000.00 of 10,000,000.00
  When the target becomes 8,000,000.00 and the user confirms
  Then progress is 50%
- **AC-GOL-004-02 — Link an account from another goal (BR-GOL-002)**
  Given "Trip fund" linked to "Japan trip"
  When the user edits "Car" to link "Trip fund"
  Then it is not offered
- **AC-GOL-004-03 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes

**Edge cases**
- Lowering the target below the saved amount makes the goal reached.

**Assumptions**
- Editing is a team proposal.

**Traceability:** FR-GOL-004 · BR-GOL-001, BR-GOL-002, BR-XCT-010 · SRC L263

### FR-GOL-005 — Delete a goal

**Description:** Deleting releases linked accounts without touching them.

**Actor:** user · **Trigger:** deleting

**Preconditions**
- None.

**Main flow**
1. The system asks to confirm (BR-XCT-010) and deletes; linked accounts become free.

**Alternative and error flows**
- None.

**Postconditions**
- Accounts and balances are unchanged.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| goal | reference | yes | — | — | BR-XCT-010 |

**Acceptance criteria**

- **AC-GOL-005-01 — Accounts released (BR-XCT-010)**
  Given "Japan trip" linked to "Trip fund"
  When the user deletes the goal and confirms
  Then "Trip fund" keeps its balance and can be linked to another goal
- **AC-GOL-005-02 — Declined (BR-XCT-010)**
  Given a goal
  When the user declines the confirmation
  Then it still exists

**Edge cases**
- None.

**Assumptions**
- Deleting is a team proposal.

**Traceability:** FR-GOL-005 · BR-XCT-010 · SRC L263

### FR-GOL-006 — Goal notifications

**Description:** One notification the first time a goal gets to half of its target and one the first time it is reached.

**Actor:** system · **Trigger:** saved ≥ half of the target, and saved ≥ target, for the first time

**Preconditions**
- Goals notification type on.

**Main flow**
1. When a change makes the goal get to half of its target for the first time without reaching it, the system notifies (BR-GOL-010).
2. When the goal becomes reached and reachedNotified is false, the system notifies and sets it.

**Alternative and error flows**
- None.

**Postconditions**
- No repeat notification for that goal, neither of half nor of the target.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-GOL-010 |

**Acceptance criteria**

- **AC-GOL-006-01 — Reached once**
  Given "Car" at 2,950,000.00 of 3,000,000.00, linked to "Car fund"
  When an income of 50,000.00 enters "Car fund"
  Then the user is notified that "Car" was reached
- **AC-GOL-006-02 — Not repeated**
  Given "Car" reached and notified, then dropping below the target and reaching it again
  When it is reached again
  Then no new notification is sent
- **AC-GOL-006-03 — Half, once (BR-GOL-010)**
  Given "Car" at 1,400,000.00 of 3,000,000.00, linked to "Car fund"
  When an income of 100,000.00 enters "Car fund", an expense of 50,000.00 leaves it and another income of 50,000.00 enters
  Then the user is notified once, with the first income, that "Car" has half of its target
- **AC-GOL-006-04 — Not of half (BR-GOL-010)**
  Given "Car" created at 1,500,000.00 of 3,000,000.00, and "Trip" at 100,000.00 of 1,000,000.00
  When an income enters the account of "Car", and one of 900,000.00 the account of "Trip"
  Then "Car" is not told of its half, and the only notification of "Trip" is that it was reached

**Edge cases**
- A goal created already reached notifies immediately.
- A goal that already had half of its target when this notification was added is not told of it.

**Assumptions**
- The events are a team proposal.

**Traceability:** FR-GOL-006 · BR-GOL-003, BR-GOL-010 · DEC-318 · SRC L178

### FR-GOL-007 — Shared goal

**Actor:** owner of a joint savings or general account · **Trigger:** creating a goal on it

**Main flow**
1. The owner creates a goal and links it to the joint account (BR-GOL-005); every member sees it.

**Acceptance criteria**

- **AC-GOL-007-01 — Progress is the joint account's balance (BR-GOL-005)**
  Given the joint savings account "Trip" of Ana and Luis with 1,200,000.00 and a shared goal of 3,000,000.00 COP
  When a member looks at the goal
  Then saved is 1,200,000.00 and 40%
- **AC-GOL-007-02 — Only the owner changes it (BR-GOL-006)**
  Given the goal owned by Ana
  When Luis looks for editing its target
  Then it is not offered; when Ana changes it, Luis is told
- **AC-GOL-007-03 — Reaching it notifies everyone (BR-GOL-006)**
  Given the goal at 2,900,000.00
  When Luis transfers 100,000.00 into "Trip"
  Then Ana and Luis are notified that the goal was reached

**Traceability:** FR-GOL-007 · BR-GOL-005, BR-GOL-006, BR-GOL-002 · DEC-112, DEC-330

### FR-GOL-008 — Contributions to a shared goal

**Actor:** member · **Trigger:** looking at a shared goal

**Main flow**
1. The system shows the total and each member's contribution (BR-SHR-007).

**Acceptance criteria**

- **AC-GOL-008-01 — Each member's part (BR-SHR-007)**
  Given Ana transferred 700,000.00 and Luis 500,000.00 into "Trip"
  When a member looks at the goal
  Then the total is 1,200,000.00, Ana 700,000.00 and Luis 500,000.00
- **AC-GOL-008-02 — A member who left (BR-GOL-005)**
  Given Luis contributed 500,000.00 and then left "Trip"
  When Ana looks at the goal
  Then Luis's 500,000.00 still count, under his name

**Traceability:** FR-GOL-008 · BR-GOL-005, BR-SHR-007 · DEC-112

### FR-GOL-009 — Create a savings challenge

**Actor:** user · **Trigger:** creating a challenge

**Preconditions**
- Connectivity; the user has a goal not reached and at least one friend.

**Main flow**
1. The user enters a name and an end date, chooses one of their goals and 1 to 9 friends.
2. After confirming, the challenge exists with the user in it and the friends are invited.

**Acceptance criteria**

- **AC-GOL-009-01 — Created (BR-GOL-007)**
  Given Ana has the goal "Trip" at 40 % and is friends with Luis
  When she creates "December saving" ending in 30 days and invites Luis
  Then the challenge shows Ana at 0 % and Luis invited
- **AC-GOL-009-02 — End date too close (BR-GOL-007)**
  Given an end date 3 days ahead
  When Ana creates the challenge
  Then it is refused and nothing is created
- **AC-GOL-009-03 — Goal already in a challenge (BR-GOL-007)**
  Given "Trip" is in an open challenge
  When Ana creates another one with "Trip"
  Then it is refused

**Traceability:** FR-GOL-009 · BR-GOL-007 · DEC-210

### FR-GOL-010 — Join or leave a savings challenge

**Actor:** invited friend, member or creator · **Trigger:** invitation or challenge open

**Main flow**
1. The invited friend accepts choosing one of their goals, or declines.
2. A member leaves; the creator renames or cancels.

**Acceptance criteria**

- **AC-GOL-010-01 — Joined with a goal (BR-GOL-007)**
  Given Luis is invited to "December saving" and has the goal "Bike" at 25 %
  When he accepts with "Bike"
  Then everyone in the challenge sees Luis at 0 %
- **AC-GOL-010-02 — A reached goal does not take part (BR-GOL-007)**
  Given Luis's only goal is reached
  When he accepts
  Then he is asked for a goal not reached and is not joined

**Traceability:** FR-GOL-010 · BR-GOL-007 · DEC-210

### FR-GOL-011 — Challenge standings

**Actor:** system · **Trigger:** opening a challenge; its end date

**Acceptance criteria**

- **AC-GOL-011-01 — Percentages only (BR-GOL-008)**
  Given Ana joined with 400,000.00 of 1,000,000.00 and Luis with 50,000.00 of 300,000.00, and each saved 100,000.00 since then
  When either opens the challenge
  Then they read Luis 40 % and Ana 16 %, in that order, without amounts nor goal names
- **AC-GOL-011-02 — Closed on the end date (BR-GOL-008)**
  Given the challenge ends today with Ana at 55 % and Luis at 55 %
  When the day ends
  Then the challenge is closed with both first and everyone is notified

**Traceability:** FR-GOL-011 · BR-GOL-008 · DEC-210, DEC-242

### FR-GOL-012 — Share a reached goal

**Actor:** user · **Trigger:** a goal reached its target

**Acceptance criteria**

- **AC-GOL-012-01 — Achievement card (BR-XCT-011)**
  Given the goal "Trip" reached its target
  When the user shares the achievement
  Then an image with "Goal reached", "Trip", its icon and the date is shared
- **AC-GOL-012-02 — Hidden amounts (FR-SET-003)**
  Given amounts are hidden
  When the user shares the achievement
  Then the image shows no amount

**Traceability:** FR-GOL-012 · DEC-211
