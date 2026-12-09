# SOC — Social: specification

> Detailed specification of the social domain.
> Requirements: `../01-elicitation/domains/soc-social.md`.

## 1. Overview

Users find each other by name or username, see a public profile without financial data, become
friends, block and report. Friendship is the condition to chat and to share.

Depends on: AUT (profile, photo), STK (personal streak), XCT (search rule).

## 2. Entities

### Friend request

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| sender, receiver | Users | references | yes | different; no block either way | — | sender |
| state | State | enum | yes | pending, accepted, declined, cancelled | pending | system |
| answeredAt | When declined or accepted | timestamp | no | server time | — | system |

### Friendship, block, report

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| friendship | Two users | pair | — | at most one per pair | — | system |
| block | Blocker and blocked | pair | — | one per direction | — | blocker |
| report | Reporter, user or message, reason, text, reported text | record | — | reason of BR-SOC-006; text ≤ 500 | — | reporter |

## 3. Functional requirements

### FR-SOC-001 — Search users

**Actor:** user · **Trigger:** typing in the user search

**Preconditions**
- Connectivity.

**Main flow**
1. The user types; results update while typing (BR-SOC-001).
2. More results load 20 at a time.

**Alternative and error flows**
- **A1 — Over 30 searches in a minute**: refused until the minute passes, with a notice.

**Acceptance criteria**

- **AC-SOC-001-01 — Fragments in any order (BR-SOC-001)**
  Given users "Ana Pérez" (ana.perez) and "Ana Gómez" (anag)
  When the user searches "perez ana"
  Then only Ana Pérez appears
- **AC-SOC-001-02 — Accents and case (BR-SOC-001)**
  Given the user "José Núñez" (jnunez)
  When the user searches "NUNEZ"
  Then José Núñez appears
- **AC-SOC-001-03 — Pages of 20 (BR-SOC-001)**
  Given 45 users match "a"
  When the user searches "a" and asks for more twice
  Then 20, 20 and 5 results arrive, ordered by username
- **AC-SOC-001-04 — Blocked users never appear (BR-SOC-001)**
  Given Ana blocked Luis and Marta blocked Ana
  When Ana searches "luis" or "marta"
  Then neither appears, and Luis does not find Ana either
- **AC-SOC-001-05 — Rate limit (BR-SOC-001)**
  Given Ana made 30 searches in the current minute
  When she makes another one
  Then it is refused
- **AC-SOC-001-06 — Public fields only (BR-SOC-002)**
  Given a result
  When it is shown
  Then it has photo or icon, names and username, and no email, country, balances or friends
- **AC-SOC-001-07 — Not offline (BR-XCT-009)**
  Given Ana's device has no connection
  When she searches "luis"
  Then nothing is searched and she is told a connection is needed

**Traceability:** FR-SOC-001 · BR-SOC-001, BR-SOC-002, BR-XCT-009 · DEC-108, DEC-092, DEC-128

### FR-SOC-002 — See a public profile

**Actor:** user · **Trigger:** opening another user's profile

**Main flow**
1. The system shows BR-SOC-002's fields and the friendship state, with the actions it allows.

**Acceptance criteria**

- **AC-SOC-002-01 — What is shown (BR-SOC-002)**
  Given Luis with a current personal streak of 12 days and a best of 40
  When Ana opens his profile
  Then she sees his photo, names, username, 12 and 40, and nothing about his money or which days counted
- **AC-SOC-002-02 — Blocked (BR-SOC-002)**
  Given Luis blocked Ana
  When Ana tries to open his profile
  Then it is not available
- **AC-SOC-002-03 — Not offline, not even a friend (BR-XCT-009)**
  Given Luis is Ana's friend, so her device holds his names, and the device has no connection
  When Ana tries to open Luis's profile
  Then it is not shown and she is told a connection is needed

**Traceability:** FR-SOC-002 · BR-SOC-002, BR-STK-001, BR-XCT-009 · DEC-108, DEC-111, DEC-128

### FR-SOC-003 — Send or cancel a friend request

**Actor:** user · **Trigger:** "add friend" on a profile

**Preconditions**
- Connectivity.

**Main flow**
1. The user sends the request; the receiver is notified (friends type).
2. While pending, the sender can cancel it.

**Alternative and error flows**
- **A1 — Already friends, pending, blocked, or oneself** (BR-SOC-003): refused.
- **A2 — Declined less than 7 days ago**: refused.

**Acceptance criteria**

- **AC-SOC-003-01 — Send (BR-SOC-003)**
  Given Ana and Luis are not friends
  When Ana sends Luis a request
  Then Luis has a pending request and a notification
- **AC-SOC-003-02 — One pending at a time (BR-SOC-003)**
  Given Ana's request to Luis is pending
  When Ana or Luis sends another request to the other
  Then it is refused
- **AC-SOC-003-03 — Cancel (BR-SOC-003)**
  Given Ana's pending request to Luis
  When Ana cancels it
  Then Luis no longer sees it
- **AC-SOC-003-04 — Seven days after a decline (BR-SOC-003)**
  Given Luis declined Ana's request on 1 March at 10:00
  When Ana sends another on 8 March at 09:59, and then at 10:00
  Then the first is refused and the second is sent

**Traceability:** FR-SOC-003 · BR-SOC-003 · DEC-108

### FR-SOC-004 — Accept or decline a friend request

**Actor:** receiver · **Trigger:** request received

**Main flow**
1. Accepting creates the friendship and notifies the sender.
2. Declining tells the sender nothing.

**Acceptance criteria**

- **AC-SOC-004-01 — Accept (BR-SOC-003)**
  Given Luis has Ana's pending request
  When he accepts
  Then they are friends and Ana is notified
- **AC-SOC-004-02 — Decline silently (BR-SOC-003)**
  Given Luis has Ana's pending request
  When he declines
  Then they are not friends, Ana gets no notification and sees the request is no longer pending

**Traceability:** FR-SOC-004 · BR-SOC-003 · DEC-108

### FR-SOC-005 — Remove a friend

**Actor:** user · **Trigger:** "remove friend"

**Main flow**
1. After confirming, the friendship ends for both (BR-SOC-004).

**Acceptance criteria**

- **AC-SOC-005-01 — Shared things go on (BR-SOC-004)**
  Given Ana and Luis are friends and members of the joint account "House"
  When Ana removes Luis as a friend
  Then both are still members of "House" and either can leave it
- **AC-SOC-005-02 — Chat read-only and no invitations (BR-SOC-004)**
  Given Ana and Luis had a chat with a streak of 5
  When the friendship ends
  Then the chat shows its messages but nobody can write, the streak is over, and neither can invite the other

**Traceability:** FR-SOC-005 · BR-SOC-004 · DEC-108

### FR-SOC-006 — Block or unblock a user

**Actor:** user · **Trigger:** "block" on a profile or a chat

**Main flow**
1. After confirming, the block applies at once (BR-SOC-005).
2. The user can unblock later from the list of blocked users.

**Acceptance criteria**

- **AC-SOC-006-01 — Blocking ends contact (BR-SOC-005)**
  Given Ana and Luis are friends with a pending invitation from Ana to "Party"
  When Ana blocks Luis
  Then they are not friends, the invitation is cancelled, and neither can find, request or write to the other one to one
- **AC-SOC-006-02 — Group chats unchanged (BR-SOC-005)**
  Given Ana and Luis are in the group chat "Trip" and the joint account "House"
  When Ana blocks Luis
  Then both still see each other's messages in both chats and stay members of "House"
- **AC-SOC-006-03 — Unblocking (BR-SOC-005)**
  Given Ana blocked Luis
  When she unblocks him
  Then they can find each other and send requests, but they are not friends

**Traceability:** FR-SOC-006 · BR-SOC-005 · DEC-109

### FR-SOC-007 — Report a user or a message

**Actor:** user · **Trigger:** "report" on a profile or a message

**Main flow**
1. The user chooses a reason and may add a text; the report is stored (BR-SOC-006).
2. The user is offered to block the reported user.

**Acceptance criteria**

- **AC-SOC-007-01 — Reasons (BR-SOC-006)**
  Given Ana reports Luis
  When she looks at the reasons
  Then she sees spam, harassment or bullying, sexual or violent content, impersonation, and other
- **AC-SOC-007-02 — Reported version kept (BR-SOC-006)**
  Given Luis's message "You owe me" reported by Ana as harassment
  When Luis edits it to "Hi" within 15 minutes
  Then the report keeps "You owe me"
- **AC-SOC-007-03 — Text limit (BR-SOC-006)**
  Given a report with a text of 501 characters
  When it is sent
  Then it is refused; 500 is accepted
- **AC-SOC-007-04 — Reported user not told (BR-SOC-006)**
  Given Ana reports Luis
  When the report is stored
  Then Luis receives nothing
- **AC-SOC-007-05 — Group chats too (BR-SOC-006)**
  Given Ana and Pedro, who are not friends, are in the group chat "Trip"
  When Ana reports Pedro's message as spam
  Then the report is stored, although blocking does not change that chat

**Traceability:** FR-SOC-007 · BR-SOC-006 · DEC-109, DEC-118

### FR-SOC-008 — Accept the terms of use

**Actor:** user · **Trigger:** first opening of the chat

**Main flow**
1. The terms are shown in the app's language with "accept"; the chat opens only after accepting (BR-SOC-007).

**Acceptance criteria**

- **AC-SOC-008-01 — Cannot be skipped (BR-SOC-007)**
  Given Ana never accepted the terms
  When she opens the chat and leaves without accepting
  Then she cannot see or send messages
- **AC-SOC-008-02 — New version (BR-SOC-007)**
  Given Ana accepted version 1
  When version 2 is published
  Then she must accept version 2 before using the chat again

**Traceability:** FR-SOC-008 · BR-SOC-007 · DEC-109, DEC-127 · Q-SET-003 (final text)
