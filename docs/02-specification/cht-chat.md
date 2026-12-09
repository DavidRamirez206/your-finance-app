# CHT — Chat: specification

> Detailed specification of the chat domain.
> Requirements: `../01-elicitation/domains/cht-chat.md`.

## 1. Overview

Text messages one to one between friends, in free group chats among friends, and in the membership
chat of each shared thing. Messages are delivered live while a chat is open and by push otherwise.

Depends on: SOC (friends, blocks, reports, terms), SHR (memberships, events), NOT (push), STK.

## 2. Entities

### Conversation

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| kind | One-to-one, free group or membership | enum | yes | — | — | system |
| name | Name of a free group chat | text | free group | 1–30 | — | creator |
| participants | Users | references | yes | 2 (one-to-one); ≤ 10 (free group); the thing's members | — | system |

### Message

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| author | Writer, or "Deleted user" | reference | no | — | — | system |
| text | Content | text | yes | 1–1,000 (BR-CHT-001) | — | author |
| sentAt | Arrival at the server | timestamp | yes | server time | — | system |
| edited, deleted | Marks | booleans | yes | within 15 minutes (BR-CHT-003) | false | author |
| event | Event of the shared thing shown in the chat | reference | no | membership chats | — | system |

## 3. Functional requirements

### FR-CHT-001 — Chat with a friend

**Actor:** user · **Trigger:** opening a friend's chat

**Preconditions**
- Friends; no block either way; terms accepted (BR-SOC-007).

**Main flow**
1. The user writes and sends; the friend receives it (FR-CHT-006).

**Acceptance criteria**

- **AC-CHT-001-01 — Send to a friend (BR-CHT-004)**
  Given Ana and Luis are friends
  When Ana sends "Hi"
  Then Luis receives "Hi" with Ana as author and the server's time
- **AC-CHT-001-02 — Length (BR-CHT-001)**
  Given a message of 1,001 characters
  When Ana sends it
  Then it is refused; 1,000 is sent, and one of only spaces is refused
- **AC-CHT-001-03 — Not friends (BR-CHT-004)**
  Given Ana and Marta are not friends
  When Ana tries to write to Marta
  Then it is not possible
- **AC-CHT-001-04 — Thirty per minute (BR-CHT-002)**
  Given Ana sent 30 messages in the current minute across her chats
  When she sends another
  Then it waits until the minute passes and she is told

**Traceability:** FR-CHT-001 · BR-CHT-001, BR-CHT-002, BR-CHT-004 · DEC-110

### FR-CHT-002 — Free group chat

**Actor:** creator, members · **Trigger:** creating a group chat

**Main flow**
1. The creator names it and adds friends of theirs; each is told.
2. Members write; the creator adds and removes people; anyone leaves.

**Acceptance criteria**

- **AC-CHT-002-01 — Create with friends (BR-CHT-005)**
  Given Ana is friends with Luis and Marta, who are not friends of each other
  When Ana creates "Trip" with both
  Then the three write in "Trip" and Luis and Marta are told they were added
- **AC-CHT-002-02 — Only the creator's friends (BR-CHT-005)**
  Given Pedro is not Ana's friend
  When Ana adds Pedro to "Trip"
  Then it is refused
- **AC-CHT-002-03 — Ten people (BR-CHT-005)**
  Given "Trip" has 10 people
  When Ana adds another friend
  Then it is refused
- **AC-CHT-002-04 — Creator leaves (BR-CHT-005)**
  Given "Trip" created by Ana, Luis added before Marta
  When Ana leaves
  Then Luis manages "Trip"

**Traceability:** FR-CHT-002 · BR-CHT-005 · DEC-110

### FR-CHT-003 — Membership chat

**Actor:** members, system · **Trigger:** a shared thing exists

**Main flow**
1. The members write in it.
2. The system posts the thing's events: outflows of a joint account, payments of a shared fixed expense, members joining and leaving, owner's changes of amount, split, target or date.

**Acceptance criteria**

- **AC-CHT-003-01 — Members only (BR-CHT-004)**
  Given the joint account "House" of Ana and Luis
  When Marta, not a member, looks for its chat
  Then she cannot see it; when Luis leaves "House", he no longer sees it
- **Withdrawn: AC-CHT-003-02** — Approval event shown (DEC-117: there are no approvals)
- **AC-CHT-003-04 — Outflow event shown (BR-ACC-019)**
  Given the joint account "House" of Ana and Luis
  When Ana withdraws 50,000.00 to her "Wallet"
  Then the chat of "House" shows "Ana withdrew 50,000.00 from House", and nobody can vote on it
- **AC-CHT-003-03 — Ordinary transactions are not posted (FR-NOT-006)**
  Given Luis records a transfer into "House"
  When the members look at the chat
  Then no message about it appears

**Traceability:** FR-CHT-003 · BR-CHT-004, BR-ACC-019 · DEC-110, DEC-117

### FR-CHT-004 — Edit or delete a message

**Actor:** author · **Trigger:** editing or deleting a message

**Main flow**
1. Within 15 minutes of its arrival at the server, the author edits or deletes it (BR-CHT-003).

**Acceptance criteria**

- **AC-CHT-004-01 — Edit within 15 minutes (BR-CHT-003)**
  Given Ana's message received at 10:00:00
  When she edits it at 10:14:59
  Then it changes and shows "edited"; at 10:15:00 editing is refused
- **AC-CHT-004-02 — Delete (BR-CHT-003)**
  Given Ana's message received at 10:00
  When she deletes it at 10:05
  Then Luis sees "Message deleted"
- **AC-CHT-004-03 — Only the author (BR-CHT-003)**
  Given Ana's message
  When Luis tries to edit or delete it
  Then it is not possible
- **AC-CHT-004-04 — Hidden text kept 30 days (DEC-157)**
  Given Ana deleted her message "You owe me"
  When the daily job runs 29 days later and again 31 days later
  Then the hidden text is still on the server the first time and erased the second
- **AC-CHT-004-05 — An open report keeps it (DEC-157)**
  Given Luis reported Ana's deleted message and the report is not resolved
  When the daily job runs 31 days after the deletion
  Then the hidden text stays; once the report is resolved, the next run erases it

**Traceability:** FR-CHT-004 · BR-CHT-003 · DEC-110

### FR-CHT-005 — Write without a connection

**Withdrawn** (DEC-128): chat actions need a connection (BR-XCT-009).

- **Withdrawn: AC-CHT-005-01** — Sent on reconnection

**Traceability:** FR-CHT-005 · BR-CHT-007, BR-XCT-009 · DEC-110, DEC-128

### FR-CHT-007 — Messages written without a connection

**Actor:** user · **Trigger:** sending without a connection

**Main flow**
1. The device keeps the new message as pending, with its own id (BR-CHT-007).
2. When the connection returns, pending messages go in the order written, each on its own (BR-CHT-008); the server gives each its time and place.

**Alternative and error flows**
- **A1 — No longer allowed** (BR-CHT-004, BR-CHT-008): the message stays marked "Not sent" with the reason; the user copies or discards it.
- **A2 — Over the limit** (BR-CHT-002): it waits and goes by itself when the window allows it.

**Acceptance criteria**

- **AC-CHT-007-01 — Sent once on reconnection (BR-CHT-007)**
  Given Ana wrote "a" and then "b" to Luis without a connection
  When the connection returns and the answer to "a" is lost, so it is sent again
  Then Luis has "a" once and then "b", each with the server's time
- **AC-CHT-007-02 — One refused, the others go (BR-CHT-008)**
  Given Ana wrote to Luis and to the group chat "Trip" without a connection, and Luis ended the friendship meanwhile
  When the connection returns
  Then the message to Luis shows "Not sent" with the reason and the one to "Trip" is sent
- **AC-CHT-007-03 — Changed before leaving (BR-CHT-008)**
  Given Ana's pending message "helo"
  When she changes it to "hello" without a connection, and later removes another pending one
  Then only "hello" reaches the chat
- **AC-CHT-007-04 — Edits need a connection (BR-CHT-003, BR-XCT-009)**
  Given Ana's message already sent and no connection
  When she tries to edit or delete it
  Then she is told a connection is needed and nothing changes

**Traceability:** FR-CHT-007 · BR-CHT-002, BR-CHT-003, BR-CHT-004, BR-CHT-007, BR-CHT-008 · DEC-155

### FR-CHT-006 — Receive messages

**Actor:** system · **Trigger:** a message reaches the server

**Main flow**
1. A participant with that chat open receives it at once.
2. Otherwise they receive a push notification (chat type, high priority).

**Acceptance criteria**

- **AC-CHT-006-01 — Chat closed (BR-NOT-008)**
  Given Luis's app is in the background
  When Ana sends him "Hi"
  Then Luis gets a push notification with Ana's name and the text, unless he turned chat notifications off
- **AC-CHT-006-03 — One connection for every chat (DEC-118)**
  Given Luis has open a one-to-one chat with Ana, then the group chat "Trip", then the chat of "House"
  When messages arrive in each while it is open
  Then each one is delivered live over the same connection
- **AC-CHT-006-05 — An open chat stops counting by itself (DEC-157)**
  Given Luis had the chat with Ana on screen and his connection was cut without closing
  When Ana writes more than 60 seconds after his last refresh
  Then Luis gets the push again
- **AC-CHT-006-06 — A restarted instance forgets its open chats (DEC-157)**
  Given an instance stopped while Luis had a chat open on it
  When it starts again
  Then that open chat no longer counts and Luis gets pushes for it
- **AC-CHT-006-02 — Deleted author (BR-CHT-006)**
  Given Ana wrote to Luis and later deleted her profile
  When Luis opens the chat
  Then her messages remain, with author "Deleted user"

- **AC-CHT-006-04 — Read offline, write pending (BR-CHT-007, DEC-155)**
  Given Ana's device holds her chat with Luis and loses its connection
  When she opens the chat and then sends "hola"
  Then she reads every message already on the device, "hola" waits as pending, and it reaches Luis once, when the connection returns

**Traceability:** FR-CHT-006 · BR-CHT-006, BR-CHT-007, BR-NOT-008, BR-XCT-009 · DEC-110, DEC-118, DEC-128
