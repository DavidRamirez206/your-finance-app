# SHR — Sharing: membership, invitations and approvals

> Requirements catalog for the common sharing mechanism.
> Source: decisions of the product owner (DEC-104 to DEC-115); the client meeting notes do not cover it.

## Scope

One mechanism shared by every shared thing: shopping lists (SHP), groups (GRP), joint accounts (ACC),
shared goals (GOL) and shared fixed expenses (PLN). A linked debt (DBT) is offered with the same
invitation states. It covers who belongs, how people are invited, how ownership passes on, the
approval of money leaving a joint account, the statistics of each member's contributions and what
happens to shared things when a user deletes their data or their profile.

## Functional requirements

### FR-SHR-001 — Invite friends to a shared thing

- **Statement:** The owner of a shared thing can invite one or more of their friends; each invitation stays pending until the friend accepts or declines it, or the owner cancels it.
- **Source:** DEC-107, DEC-108
- **Status:** confirmed
- **Rules:** BR-SHR-001, BR-SHR-002, BR-SHR-003

### FR-SHR-002 — Answer an invitation

- **Statement:** The invited user can accept or decline an invitation; only after accepting do they see the shared thing.
- **Source:** DEC-107
- **Status:** confirmed
- **Rules:** BR-SHR-001

### FR-SHR-003 — Leave a shared thing or remove a member

- **Statement:** A member can leave a shared thing and the owner can remove a member, after confirming.
- **Source:** DEC-104, DEC-107
- **Status:** confirmed
- **Rules:** BR-SHR-001, BR-SHR-004, BR-XCT-010

### FR-SHR-004 — Approve money leaving a joint account

- **Statement:** A member can request an outflow of a joint account (expense or transfer out); the other members vote to approve or reject it, and the system records it when the approval is reached.
- **Source:** DEC-105
- **Status:** confirmed
- **Rules:** BR-SHR-005, BR-ACC-019

### FR-SHR-005 — Contributions of each member

- **Statement:** The system shall show, for each shared thing, the contribution of each member as statistics.
- **Source:** DEC-105
- **Status:** confirmed
- **Rules:** BR-SHR-007

### FR-SHR-006 — Shared things when a user deletes data or profile

- **Statement:** The system shall keep every shared thing of other people when a user deletes all their data or their profile, handing over what the user owned.
- **Source:** DEC-106
- **Status:** confirmed
- **Rules:** BR-SHR-006

## Business rules

### BR-SHR-001 — Roles and invitation states

- **Rule:** A shared thing has one owner and members. An invitation is `pending`, `accepted`, `declined` or `cancelled`; only a pending invitation can change, once. At most one pending invitation exists per thing and invitee. The owner invites, removes members, cancels pending invitations and changes the thing; members use it as each domain allows and can leave.
- **On violation:** The action is refused.
- **Source:** DEC-107
- **Status:** confirmed
- **Applies to:** FR-SHR-001 to FR-SHR-003

### BR-SHR-002 — Size

- **Rule:** A shared thing has at most 10 people counting the owner; pending invitations count toward the limit. Groups also keep the limit of 5 groups per user (BR-GRP-004); joint accounts and the other shared things have no limit per user.
- **On violation:** Further invitations are refused.
- **Source:** DEC-104, DEC-107
- **Status:** confirmed
- **Applies to:** FR-SHR-001

### BR-SHR-003 — Only friends are invited

- **Rule:** Only a registered user who is a friend of the inviter, and has not blocked or been blocked by them, can be invited. Ending the friendship later removes nobody: what is shared goes on, and each person can leave.
- **On violation:** The person is not offered; a request for them is refused.
- **Source:** DEC-107, DEC-108, DEC-109
- **Status:** confirmed
- **Applies to:** FR-SHR-001

### BR-SHR-004 — Ownership passes to the longest-standing member

- **Rule:** When the owner leaves or deletes their data or profile, the member who accepted earliest becomes the owner. With no members left, the thing is deleted; a joint account left with one person becomes that person's ordinary account.
- **On violation:** —
- **Source:** DEC-104, DEC-106, BR-GRP-001
- **Status:** confirmed
- **Applies to:** FR-SHR-003, FR-SHR-006

### BR-SHR-005 — Approval events

- **Rule:** An outflow request is an approval event of the joint account. Every member except the requester votes once; the event is approved with at least half of those members, rounded up (1 of 1, 1 of 2, 2 of 3, 2 of 4), and rejected at once when that can no longer be reached. It expires 72 hours after it is opened; the requester can cancel it while it is open. When approved, the server records the outflow at that moment, under the balance rules (BR-ACC-004) and the latest-transaction rule; if they fail, the event ends as failed and every member is told. The members are notified when it opens and ends, and it appears in the account's membership chat (FR-CHT-003). A shared fixed expense is approved once as a plan, and again when its amount changes; its payments need no event.
- **On violation:** The outflow is not recorded.
- **Source:** DEC-105, DEC-114
- **Status:** confirmed
- **Applies to:** FR-SHR-004, FR-PLN-009

### BR-SHR-006 — What a deletion hands over

- **Rule:** In one database transaction, deleting all data or the profile: hands over every shared thing the user owned (BR-SHR-004); removes the user from those where they were a member, keeping what they contributed (items, activity, transactions, contributions); keeps their transactions in joint accounts with author "Deleted user" and without category or payment method (BR-ACC-024); removes their personal accounts shared with groups from the groups; keeps the debts of other users from splits as those users' records, without a link to the user; cancels pending invitations sent or received. Friends, friend requests, blocks, chats and streaks are deleted only with the profile; chat messages stay for the others (BR-CHT-006).
- **On violation:** Nothing is deleted.
- **Source:** DEC-106, DEC-110
- **Status:** confirmed
- **Applies to:** FR-SHR-006, FR-SET-009, FR-SET-010

### BR-SHR-007 — Contribution statistics

- **Rule:** For a joint account, a shared goal or a shared fixed expense, a member's contribution is the sum of their transfers into the joint account minus the outflows they requested or recorded from it, in the account's currency, for the selected period. For a shopping list, it is the number of items each member added and the sum of their prices. For a group, it is the shared expenses each member attached and their sum in the local currency. A deleted user's contributions keep counting under "Deleted user".
- **On violation:** —
- **Source:** DEC-105, DEC-112
- **Status:** assumed
- **Assumption:** The client asked for "individual contributions" of every shared thing; what counts as a contribution in lists and groups is our proposal.
- **Applies to:** FR-SHR-005

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-106 | A deletion that hands over shared things is atomic: either everything happens or nothing does. | reliability |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| FR-SOC-003 | Social | Friendship is required to invite. |
| BR-ACC-019 | Accounts | Money leaving a joint account is approved. |
| FR-CHT-003 | Chat | Events appear in the membership chat. |
