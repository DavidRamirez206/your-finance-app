# SHP — Shopping lists: specification

> Detailed specification of the shopping lists domain.
> Requirements: `../01-elicitation/domains/shp-shopping-lists.md`.

## 1. Overview

Shopping lists hold priced items in one currency and can be shared with friends (DEC-107, DEC-108).
The owner manages the list and its members; members work on the items. Lists never create transactions.

Depends on: AUT (usernames), NOT (sharing notifications), XCT.

## 2. Entities

### Shopping list

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | Owner | reference | yes | — | creator | system |
| name | Name | text | yes | 1–30 | — | owner |
| description | Description | text | no | ≤ 500 | empty | owner |
| currency | Currency | currency code | yes | — | local | owner |
| members | Accepted members | references | no | — | none | system |
| invitations | Pending invitations | references | no | — | none | owner |

### Item

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| name | Name | text | yes | 1–50 | — | owner / member |
| price | Price | money | yes | 0.00–999,999,999.99 (BR-SHP-005) | — | owner / member |
| quantity | How many units | integer | yes | 1–999 (BR-SHP-007) | 1 | owner / member |
| bought | Checked off | boolean | yes | — | false | owner / member |
| recorded | Its purchase is already an expense | boolean | yes | only while bought (BR-SHP-008) | false | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Invited: owner invites
    Invited --> Member: invitee accepts
    Invited --> [*]: declined or invitation withdrawn
    Member --> [*]: leaves or is revoked
```

## 4. Domain invariants

- BR-SHP-002 — Only the owner changes list data, members and deletion.
- BR-SHP-003 — Deleting a list removes it for everyone.
- BR-SHP-006 — A list holds at most 50 items.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| ListInvitation, InvitationAccepted, MemberLeft, AccessRevoked, ListDeleted, ItemsChanged | sharing actions | NOT (sharing type) |

Item changes are grouped: one notification per editor per list per 10 minutes.

## 6. Permissions

Owner: everything. Members: read the list; add, edit, check off and remove items; leave. Invitees:
nothing until they accept.

## 7. Functional requirements

### FR-SHP-001 — Create a shopping list

**Description:** Name, description, currency and items.

**Actor:** user · **Trigger:** creating a list

**Preconditions**
- None.

**Main flow**
1. The user fills name, description, currency and items (BR-SHP-001, BR-SHP-005).
2. The system asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Invalid field**: rejected.

**Postconditions**
- The creator is the owner.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 | — | BR-SHP-001 |
| currency | currency code | yes | user's | local | BR-SHP-001 |
| items | list | no | name 1–50, price 0.00–999,999,999.99 | none | BR-SHP-001, BR-SHP-005 |

**Acceptance criteria**

- **AC-SHP-001-01 — Create (BR-SHP-001)**
  Given a user
  When they create "Market" in COP with items "Rice" 4,500.00 and "Eggs" 15,000.00 and confirm
  Then "Market" exists with 2 items
- **AC-SHP-001-02 — Price zero allowed (BR-SHP-005)**
  Given a new item "Free sample"
  When its price is 0.00
  Then it is accepted, and −1.00 is rejected
- **AC-SHP-001-03 — Item name length (BR-SHP-001)**
  Given a new item
  When its name has 51 characters
  Then it is rejected
- **AC-SHP-001-04 — Confirmation (BR-XCT-010)**
  Given a list filled in
  When the user declines the confirmation
  Then nothing is created

**Edge cases**
- No transaction or balance changes.

**Traceability:** FR-SHP-001 · BR-SHP-001, BR-SHP-005, BR-XCT-010 · SRC L264

### FR-SHP-002 — See shopping lists

**Description:** Lists the user owns or belongs to, plus pending invitations.

**Actor:** user · **Trigger:** opening shopping lists

**Preconditions**
- None.

**Main flow**
1. The system shows owned lists, shared-with-me lists (with the owner's username) and pending invitations.

**Alternative and error flows**
- **A1 — None**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-SHP-002-01 — Owned and shared**
  Given Ana owns "Market" and is a member of Luis's "Party"
  When she opens shopping lists
  Then both are listed and "Party" shows Luis's username

**Edge cases**
- None.

**Traceability:** FR-SHP-002 · SRC L264

### FR-SHP-003 — Edit a list and its items

**Description:** Owner edits list data; owner and members edit items.

**Actor:** owner, member · **Trigger:** editing

**Preconditions**
- The user is owner or member.

**Main flow**
1. The user edits within their role (BR-SHP-002); the system validates (BR-SHP-001), asks to confirm (BR-XCT-010), except for adding an item, which applies at once (DEC-197), and saves.
2. Members are notified of item changes (BR-SHP-004 grouping, section 5).

**Alternative and error flows**
- **A1 — Member edits list data** (BR-SHP-002): not allowed.

**Postconditions**
- Every member sees the change.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name, description, currency | — | owner only | BR-SHP-001 | current | BR-SHP-002 |
| items | list | owner or member | BR-SHP-001, BR-SHP-005 | current | BR-SHP-002 |

**Acceptance criteria**

- **AC-SHP-003-01 — Member adds an item (BR-SHP-002)**
  Given Ana member of "Party"
  When she adds "Ice" 8,000.00
  Then Luis sees "Ice" in "Party"
- **AC-SHP-003-02 — Member cannot rename (BR-SHP-002)**
  Given Ana member of "Party"
  When she tries to rename the list
  Then it is not allowed
- **AC-SHP-003-03 — Name validation (BR-SHP-001)**
  Given Luis renames "Party" to an empty name
  When he saves
  Then it is rejected
- **AC-SHP-003-04 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes

- **AC-SHP-003-05 — At most 50 items (BR-SHP-006)**
  Given the list "Party" has 50 items
  When Luis adds another item
  Then it is rejected and the list keeps 50 items

**Edge cases**
- Changing the currency does not convert prices (BR-SHP-005).

**Traceability:** FR-SHP-003 · BR-SHP-001, BR-SHP-002, BR-SHP-006, BR-XCT-010 · SRC L264; DEC-198

### FR-SHP-004 — Check off items

**Description:** Mark items bought or not.

**Actor:** owner, member · **Trigger:** checking an item

**Preconditions**
- Owner or member (BR-SHP-002).

**Main flow**
1. The user toggles the item; every member sees it.

**Alternative and error flows**
- None.

**Postconditions**
- Totals update (FR-SHP-005).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| bought | boolean | yes | — | false | BR-SHP-002 |

**Acceptance criteria**

- **AC-SHP-004-01 — Member checks off (BR-SHP-002)**
  Given Ana member of "Party"
  When she checks off "Ice"
  Then Luis sees "Ice" as bought

**Edge cases**
- Checking off needs no confirmation (it is reversible and not a creation, change of data or deletion).

**Assumptions**
- No confirmation for checking off is a team proposal.

**Traceability:** FR-SHP-004 · BR-SHP-002 · DEC-040

### FR-SHP-005 — List total

**Description:** Total and remaining total.

**Actor:** system · **Trigger:** showing a list

**Preconditions**
- None.

**Main flow**
1. The system shows what all the items cost and what the items not bought cost, each one its price by its quantity (BR-SHP-007).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-SHP-005-01 — Totals**
  Given "Market" with "Rice" 4,500.00 (bought) and "Eggs" 15,000.00
  When the list is shown
  Then the total is 19,500.00 and the remaining 15,000.00
- **AC-SHP-005-02 — Quantity (BR-SHP-007)**
  Given "Market" with 3 "Eggs" at 4,000.00 each and "Bread" at 1,500.00 bought
  When the list is shown
  Then the total is 13,500.00 and the remaining 12,000.00; a quantity of 0 or 1,000 is refused

**Edge cases**
- Totals can exceed 999,999,999.99.

**Assumptions**
- Totals are a team proposal.

**Traceability:** FR-SHP-005 · BR-SHP-007 · DEC-267 · SRC L264

### FR-SHP-006 — Delete a list

**Description:** The owner deletes the list for everyone.

**Actor:** owner · **Trigger:** deleting

**Preconditions**
- The user is the owner (BR-SHP-002).

**Main flow**
1. The system asks to confirm, stating members will lose it (BR-XCT-010).
2. The list is deleted for every member (BR-SHP-003); members are notified.

**Alternative and error flows**
- **A1 — Member** (BR-SHP-002): cannot delete; can leave.

**Postconditions**
- The list no longer exists.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| list | reference | yes | owned | — | BR-SHP-002, BR-SHP-003 |

**Acceptance criteria**

- **AC-SHP-006-01 — Gone for all (BR-SHP-003)**
  Given "Party" owned by Luis with member Ana
  When Luis deletes it and confirms
  Then Ana no longer has "Party" and receives a notification
- **AC-SHP-006-02 — Member cannot delete (BR-SHP-002)**
  Given Ana member of "Party"
  When she looks at its actions
  Then delete is not offered
- **AC-SHP-006-03 — Confirmation (BR-XCT-010)**
  Given Luis asks to delete
  When he declines
  Then the list remains

**Edge cases**
- None.

**Traceability:** FR-SHP-006 · BR-SHP-002, BR-SHP-003, BR-XCT-010 · DEC-040

### FR-SHP-007 — Invite a member

**Description:** By choosing friends, with the common invitation mechanism (FR-SHR-001).

**Actor:** owner · **Trigger:** inviting

**Preconditions**
- Connectivity; the user is the owner.

**Main flow**
1. The owner chooses one or more friends (BR-SHR-003); the server checks the friendship and the size (BR-SHR-002).
2. An invitation is created and the invitee is notified (BR-SHP-004).

**Alternative and error flows**
- **A1 — No match**: generic message.
- **A2 — Already member or invited**: not duplicated.

**Postconditions**
- The invitee sees the invitation, not the list.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| friends | users | yes | current friends; ≤ 10 people with the owner | — | BR-SHR-002, BR-SHR-003, BR-SHP-002 |

**Acceptance criteria**

- **AC-SHP-007-01 — Invite (BR-SHP-004)**
  Given Luis owns "Party"
  When he invites "ana.perez"
  Then Ana receives an invitation notification and does not yet see the list
- **Withdrawn: AC-SHP-007-02 — No suggestions** (DEC-108: the owner chooses among friends).
- **AC-SHP-007-04 — Only friends (BR-SHR-003)**
  Given Luis is friends with Ana and not with Marta
  When he invites people to "Party"
  Then Ana is offered and Marta is not
- **AC-SHP-007-03 — Only the owner invites (BR-SHP-002)**
  Given Ana member of "Party"
  When she looks for invite
  Then it is not offered

**Edge cases**
- Inviting oneself is refused.

**Traceability:** FR-SHP-007 · BR-AUT-008, BR-SHP-002, BR-SHP-004, BR-SHR-002, BR-SHR-003 · DEC-027, DEC-040, DEC-107 · SRC L264

### FR-SHP-008 — Accept or decline an invitation

**Description:** The invitee decides.

**Actor:** invitee · **Trigger:** answering an invitation

**Preconditions**
- A pending invitation.

**Main flow**
1. Accepting makes the invitee a member and the owner is notified (BR-SHP-004); declining closes the invitation without a notification, and the owner sees it only as closed (BR-SHR-008, DEC-136).

**Alternative and error flows**
- **A1 — List deleted meanwhile**: the invitation disappears.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| answer | enum | yes | accept, decline | — | BR-SHP-004 |

**Acceptance criteria**

- **AC-SHP-008-01 — Accept (BR-SHP-004)**
  Given Ana invited to "Party"
  When she accepts
  Then she sees "Party" and Luis is notified
- **AC-SHP-008-02 — Decline (BR-SHP-004)**
  Given Ana invited
  When she declines
  Then she does not see "Party", and Luis is not notified and sees the invitation as closed (DEC-136)

**Edge cases**
- None.

**Traceability:** FR-SHP-008 · BR-SHP-004, BR-SHR-008 · DEC-040, DEC-136

### FR-SHP-009 — Leave a list or revoke access

**Description:** Members leave; owners revoke.

**Actor:** member, owner · **Trigger:** leaving or revoking

**Preconditions**
- Connectivity.

**Main flow**
1. The system asks to confirm (BR-XCT-010).
2. The member loses access; the other party is notified (BR-SHP-004).

**Alternative and error flows**
- **A1 — Owner leaving** (BR-SHR-004, DEC-136): the member who accepted earliest becomes the owner; with nobody left the list is deleted.

**Postconditions**
- Items added by the former member stay.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| member | reference | yes | — | — | BR-SHP-002 |

**Acceptance criteria**

- **AC-SHP-009-01 — Leave (BR-SHP-004)**
  Given Ana member of "Party"
  When she leaves and confirms
  Then she no longer sees "Party" and Luis is notified
- **AC-SHP-009-02 — Revoke (BR-SHP-002)**
  Given Ana member of "Party"
  When Luis revokes her access and confirms
  Then she no longer sees "Party"
- **AC-SHP-009-03 — Confirmation (BR-XCT-010)**
  Given Ana asks to leave
  When she declines
  Then she is still a member

**Edge cases**
- None.

**Traceability:** FR-SHP-009 · BR-SHP-002, BR-SHP-004, BR-SHR-004, BR-XCT-010 · DEC-040, DEC-136

### FR-SHP-010 — Record the purchase of a list

**Description:** What was bought becomes the expense of the person who paid it.

**Actor:** owner or member · **Trigger:** asking to record the purchase

**Preconditions**
- At least one item with a price above 0 is bought and not recorded yet (BR-SHP-008).

**Main flow**
1. The system adds what the items bought and not recorded cost and starts a new expense with that amount, the currency of the list and its name as the note.
2. The user completes it and records it (FR-TRX-002).
3. The system marks those items as recorded for everyone on the list.

**Alternative and error flows**
- **A1 — Another currency than the account's:** the amount is converted with the rate of the day (BR-TRX-027).
- **A2 — The user leaves without recording:** nothing is recorded or marked.
- **A3 — The list cannot be marked** (BR-SHP-008): the expense stays recorded and the user is told.

**Postconditions**
- The expense belongs only to that person; the items keep the mark until they are not bought again.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| amount | money | yes | 0.01–999,999,999.00 | the items bought | BR-TRX-001 |

**Acceptance criteria**

- **AC-SHP-010-01 — Only what is bought (BR-SHP-005)**
  Given "Market" with Milk at 4,000.00 bought and Rice at 5,000.00 not bought
  When Ana records the purchase
  Then a new expense starts with 4,000.00; with nothing bought there is nothing to record
- **AC-SHP-010-02 — Its currency and its name (A1)**
  Given "Market" in COP
  When Ana records the purchase
  Then the expense is in COP, with "Market" as its note, and nothing is recorded until she saves it
- **AC-SHP-010-03 — Once (BR-SHP-008)**
  Given "Market" with "Eggs" bought, whose purchase Ana recorded
  When any member looks at the list
  Then "Eggs" is marked as recorded and nothing is offered to record; put back to buy and bought again, it is offered again
- **AC-SHP-010-04 — The list cannot be marked (A3)**
  Given an expense started from a list that is no longer there
  When the user records it
  Then the expense is recorded and the user is told that the list was not marked

**Edge cases**
- An expense deleted later leaves the items marked: marking them as not bought and bought again offers them.

**Traceability:** FR-SHP-010 · BR-SHP-002, BR-SHP-005, BR-SHP-007, BR-SHP-008, BR-TRX-001, BR-TRX-027, BR-XCT-010 · DEC-244, DEC-267
