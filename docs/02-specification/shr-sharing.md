# SHR — Sharing: specification

> Detailed specification of the common sharing mechanism.
> Requirements: `../01-elicitation/domains/shr-sharing.md`.

## 1. Overview

Every shared thing (shopping list, group, joint account, shared goal, shared fixed expense) has an
owner and members, invites only friends, holds at most 10 people, passes to its longest-standing
member and survives the deletion of any of its people. Money leaving a joint account is approved by
the other members through approval events.

Depends on: SOC (friends), ACC, NOT, CHT (membership chat), SET (deletion).

## 2. Entities

### Membership

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| thing | The shared thing | reference | yes | — | — | system |
| user | Member | reference | yes | one row per thing and user | — | system |
| role | Owner or member | enum | yes | exactly one owner | member | system |
| joinedAt | When the invitation was accepted | timestamp | yes | server time | — | system |

### Invitation

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| thing | The shared thing | reference | yes | — | — | owner |
| invitee | Invited friend | reference | yes | friend of the owner (BR-SHR-003) | — | owner |
| state | State | enum | yes | pending, accepted, declined, cancelled | pending | system |

### Approval event

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| account | Joint account | reference | yes | — | — | requester |
| requester | Member asking | reference | yes | — | — | system |
| outflow | The expense or transfer out asked for | transaction data | yes | BR-ACC-019 | — | requester |
| votes | One per other member | approve / reject | no | once each | — | members |
| state | State | enum | yes | open, approved, rejected, expired, cancelled, failed | open | system |
| closesAt | Expiry | timestamp | yes | opened + 72 h | — | system |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Pending: owner invites a friend
    Pending --> Accepted: invitee accepts
    Pending --> Declined: invitee declines
    Pending --> Cancelled: owner cancels, or a deletion or block
    Accepted --> [*]: member leaves or is removed
```

```mermaid
stateDiagram-v2
    [*] --> Open: member requests an outflow
    Open --> Approved: half of the others, rounded up, approve
    Open --> Rejected: approval no longer reachable
    Open --> Expired: 72 hours pass
    Open --> Cancelled: requester cancels
    Approved --> Recorded: balance and latest-transaction rules pass
    Approved --> Failed: a rule fails
```

## 4. Functional requirements

### FR-SHR-001 — Invite friends to a shared thing

**Description:** One mechanism for every shared thing.

**Actor:** owner · **Trigger:** inviting

**Preconditions**
- Connectivity; the user is the owner.

**Main flow**
1. The owner chooses one or more friends (BR-SHR-003).
2. A pending invitation is created for each; each invitee is notified (sharing type).

**Alternative and error flows**
- **A1 — Thing full** (BR-SHR-002): refused; members and pending invitations count.
- **A2 — Already a member or invited**: not duplicated.
- **A3 — Owner cancels a pending invitation**: it becomes cancelled; the invitee no longer sees it.

**Postconditions**
- The invitee sees the invitation, not the thing.

**Acceptance criteria**

- **AC-SHR-001-01 — Only friends are offered (BR-SHR-003)**
  Given Ana is friends with Luis and not with Marta
  When she invites people to her list "Party"
  Then Luis is offered and Marta is not; a request naming Marta is refused
- **AC-SHR-001-02 — Ten people at most (BR-SHR-002)**
  Given "Home" has the owner, 7 members and 2 pending invitations
  When the owner invites another friend
  Then it is refused
- **AC-SHR-001-03 — Cancel a pending invitation (BR-SHR-001)**
  Given Ana invited Luis and he has not answered
  When Ana cancels the invitation
  Then it is cancelled and Luis can no longer accept it
- **AC-SHR-001-04 — Blocked users are not invited (BR-SHR-003)**
  Given Luis blocked Ana
  When Ana invites friends
  Then Luis is not offered

**Traceability:** FR-SHR-001 · BR-SHR-001 to BR-SHR-003 · DEC-107, DEC-108, DEC-109

### FR-SHR-002 — Answer an invitation

**Actor:** invitee · **Trigger:** invitation received

**Preconditions**
- Connectivity; a pending invitation.

**Main flow**
1. The invitee accepts or declines.
2. Accepting makes them a member from that moment; the owner is notified.

**Postconditions**
- A declined invitation can be followed by a new one.

**Acceptance criteria**

- **AC-SHR-002-01 — Accept (BR-SHR-001)**
  Given Luis has a pending invitation to "Party"
  When he accepts
  Then he is a member, sees the list, and Ana is notified
- **AC-SHR-002-02 — Decline (BR-SHR-001)**
  Given Luis has a pending invitation to "Party"
  When he declines
  Then he does not see the list and the invitation cannot be accepted any more

**Traceability:** FR-SHR-002 · BR-SHR-001 · DEC-107

### FR-SHR-003 — Leave a shared thing or remove a member

**Actor:** member, owner · **Trigger:** leaving or removing

**Preconditions**
- Connectivity.

**Main flow**
1. A member leaves, or the owner removes a member, after confirming (BR-XCT-010).
2. When the owner leaves, the longest-standing member becomes the owner (BR-SHR-004).

**Postconditions**
- What the person contributed stays.

**Acceptance criteria**

- **AC-SHR-003-01 — Ownership passes on (BR-SHR-004)**
  Given "Home" owned by Ana, with Luis (joined 1 March) and Marta (joined 5 March)
  When Ana leaves
  Then Luis is the owner
- **AC-SHR-003-02 — Nobody left (BR-SHR-004)**
  Given "Party" owned by Ana with no members
  When Ana leaves
  Then the list is deleted
- **AC-SHR-003-03 — Joint account back to one person (BR-SHR-004)**
  Given the joint account "House" of Ana and Luis
  When Luis leaves
  Then "House" is Ana's ordinary account with all its transactions

**Traceability:** FR-SHR-003 · BR-SHR-001, BR-SHR-004 · DEC-104, DEC-107

### FR-SHR-004 — Approve money leaving a joint account

**Actor:** member · **Trigger:** recording an expense or a transfer out of a joint account

**Preconditions**
- Connectivity (BR-ACC-020).

**Main flow**
1. The member fills the outflow; instead of recording it, the system opens an approval event and notifies the other members; it appears in the account's membership chat.
2. Each other member approves or rejects once.
3. When the approvals reach half of the other members, rounded up, the server records the outflow at once.

**Alternative and error flows**
- **A1 — Rejected**: when the approval can no longer be reached, the event ends rejected.
- **A2 — Expired**: 72 hours after it opened.
- **A3 — Cancelled**: the requester cancels it while open.
- **A4 — Failed**: when approved, the balance or the latest-transaction rule fails; nothing is recorded and every member is told.

**Postconditions**
- Every outcome is notified to the members and shown in the membership chat.

**Acceptance criteria**

- **AC-SHR-004-01 — Approved by half, rounded up (BR-SHR-005)**
  Given the joint account "House" of Ana, Luis, Marta and Pedro with 500,000.00
  When Ana requests an expense of 120,000.00 and Luis and Marta approve
  Then the expense is recorded with author Ana and the balance is 380,000.00
- **AC-SHR-004-02 — One approval is not enough among three (BR-SHR-005)**
  Given the same account
  When Ana requests an outflow and only Luis approves
  Then it is still open
- **AC-SHR-004-03 — Rejected when unreachable (BR-SHR-005)**
  Given the same account
  When Luis and Marta reject Ana's request
  Then it ends rejected at once and nothing is recorded
- **AC-SHR-004-04 — Two people (BR-SHR-005)**
  Given the joint account "Trip" of Ana and Luis
  When Ana requests a transfer of 50,000.00 to her wallet and Luis approves
  Then the transfer is recorded
- **AC-SHR-004-05 — Expires after 72 hours (BR-SHR-005)**
  Given a request opened on 10 March at 10:00
  When nobody votes until 13 March at 10:00
  Then it ends expired and nothing is recorded
- **AC-SHR-004-06 — Fails without balance (BR-ACC-004)**
  Given "House" with 100,000.00 and a request of 80,000.00
  When Luis, before it is approved, gets approval for 50,000.00, and then Ana's request is approved
  Then Ana's request ends failed and every member is told
- **AC-SHR-004-07 — Requester cancels (BR-SHR-005)**
  Given Ana's open request
  When she cancels it
  Then it ends cancelled and nobody can vote any more

**Traceability:** FR-SHR-004 · BR-SHR-005, BR-ACC-019, BR-ACC-004 · DEC-105

### FR-SHR-005 — Contributions of each member

**Actor:** member · **Trigger:** looking at a shared thing

**Main flow**
1. The system shows, for the selected period, each member's contribution (BR-SHR-007).

**Acceptance criteria**

- **AC-SHR-005-01 — Joint account (BR-SHR-007)**
  Given in March Ana transferred 300,000.00 into "House" and requested an expense of 100,000.00, and Luis transferred 200,000.00
  When a member looks at March's contributions
  Then Ana shows 200,000.00 and Luis 200,000.00
- **AC-SHR-005-02 — Shopping list (BR-SHR-007)**
  Given Ana added 3 items worth 30,000.00 and Luis 1 item worth 5,000.00 to "Party"
  When a member looks at the contributions
  Then Ana shows 3 items and 30,000.00, Luis 1 item and 5,000.00
- **AC-SHR-005-03 — Deleted user (BR-SHR-007)**
  Given Luis transferred 200,000.00 into "House" and then deleted his profile
  When Ana looks at the contributions
  Then "Deleted user" shows 200,000.00

**Traceability:** FR-SHR-005 · BR-SHR-007 · DEC-105, DEC-112

### FR-SHR-006 — Shared things when a user deletes data or profile

**Actor:** system · **Trigger:** "delete all data" or "delete profile" (FR-SET-009, FR-SET-010)

**Main flow**
1. In the same database transaction as the deletion, the system applies BR-SHR-006.

**Postconditions**
- Nothing of other people is destroyed.

**Acceptance criteria**

- **AC-SHR-006-01 — Owned list passes on (BR-SHR-006)**
  Given Ana owns "Party" with members Luis (oldest) and Marta
  When Ana deletes all her data
  Then "Party" is still one list, owned by Luis, with all its items
- **AC-SHR-006-02 — Owned list without members (BR-SHR-006)**
  Given Ana owns "Solo" with no members
  When Ana deletes her profile
  Then "Solo" is deleted
- **AC-SHR-006-03 — Group passes on with its budgets (BR-SHR-006)**
  Given Ana owns the group "Home" with a budget and activity, and Luis is a member
  When Ana deletes her profile
  Then Luis owns "Home" with the budget and the activity
- **AC-SHR-006-04 — Member leaves, contributions stay (BR-SHR-006)**
  Given Ana is a member of Luis's list "Market" and added 2 items
  When Ana deletes all her data
  Then she is no longer a member and the 2 items remain
- **AC-SHR-006-05 — Accounts shared with groups (BR-SHR-006)**
  Given Ana shares her account "Wallet" with the group "Home"
  When Ana deletes all her data
  Then the members of "Home" no longer see "Wallet"
- **AC-SHR-006-06 — Debts of others from splits (BR-SHR-006)**
  Given Luis owes Ana 20,000.00 from a split expense
  When Ana deletes her profile
  Then Luis still has his borrowed debt of 20,000.00, with an unlinked counterparty
- **AC-SHR-006-07 — Joint account transactions (BR-ACC-024)**
  Given Ana recorded an expense of 30,000.00 "Groceries" in the joint account "House" of Ana and Luis, with balance 170,000.00
  When Ana deletes all her data
  Then "House" is Luis's ordinary account with balance 170,000.00, and the expense keeps its amount, date and note with author "Deleted user" and no category or payment method
- **AC-SHR-006-08 — Pending invitations (BR-SHR-006)**
  Given Ana invited Luis to "Party" and Marta invited Ana to "Trip"
  When Ana deletes all her data
  Then both invitations are cancelled
- **AC-SHR-006-09 — Social data only with the profile (BR-SHR-006)**
  Given Ana has friends, chats and streaks
  When she deletes all her data
  Then her friends, chats and streaks remain; when she later deletes her profile, they are deleted and her messages show "Deleted user" to the others
- **AC-SHR-006-10 — All or nothing (BR-SHR-006)**
  Given a deletion that fails halfway
  When it is checked
  Then nothing was deleted or handed over

**Traceability:** FR-SHR-006 · BR-SHR-006, BR-SHR-004, BR-ACC-024 · DEC-106
