# CHT — Chat

> Requirements catalog for the chat domain.
> Source: decisions of the product owner (DEC-109, DEC-110); the client meeting notes do not cover it.

## Scope

Text messages between users: one-to-one between friends, free group chats among friends, and the
membership chat of each shared thing, where its events also appear.

## Functional requirements

### FR-CHT-001 — Chat with a friend

- **Statement:** The user can exchange messages one to one with a friend.
- **Source:** DEC-110
- **Status:** confirmed
- **Rules:** BR-CHT-001, BR-CHT-002, BR-CHT-004

### FR-CHT-002 — Free group chat

- **Statement:** The user can create a group chat with friends of theirs, name it, add and remove people, and leave it; its members can write in it and leave.
- **Source:** DEC-110
- **Status:** confirmed
- **Rules:** BR-CHT-005

### FR-CHT-003 — Membership chat

- **Statement:** The system shall keep one chat per shared thing with its members, where they write and where the thing's events appear: outflows of a joint account and payments of a shared fixed expense, members joining and leaving, and the owner's changes of amount, split, target or date.
- **Source:** DEC-110, DEC-117
- **Status:** confirmed
- **Rules:** BR-CHT-004, BR-ACC-019

### FR-CHT-004 — Edit or delete a message

- **Statement:** The author can edit or delete their message within 15 minutes of sending it.
- **Source:** DEC-110
- **Status:** confirmed
- **Rules:** BR-CHT-003

### FR-CHT-005 — Write without a connection

- **Statement:** The user can write a message without a connection; it is sent when the connection returns.
- **Source:** DEC-110
- **Status:** withdrawn
- **Reason:** DEC-128: chat actions need a connection; offline, messages can only be read (BR-XCT-009).
- **Rules:** BR-CHT-007

### FR-CHT-006 — Receive messages

- **Statement:** The system shall deliver a message at once to a recipient who has that chat open and as a push notification otherwise.
- **Source:** DEC-110
- **Status:** confirmed
- **Rules:** BR-CHT-007, BR-NOT-002

## Business rules

### BR-CHT-001 — Content

- **Rule:** A message is text with emoji, 1 to 1,000 characters after trimming spaces at both ends. No attachments.
- **On violation:** The message is not sent.
- **Source:** DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-001 to FR-CHT-003

### BR-CHT-002 — Sending limit

- **Rule:** A user sends at most 30 messages per minute, across all chats. Beyond it, the message waits and the user is told when it can go.
- **On violation:** The message is not sent until the minute passes.
- **Source:** DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-001 to FR-CHT-003

### BR-CHT-003 — Editing and deleting

- **Rule:** During 15 minutes after the server received it, the author can edit a message (it shows "edited") or delete it (the others see "Message deleted"). After that it cannot change. A report keeps the version reported (BR-SOC-006).
- **On violation:** The change is refused.
- **Source:** DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-004

### BR-CHT-004 — Who writes where

- **Rule:** In a one-to-one chat both must be friends and neither may have blocked the other; after the friendship ends the chat is read-only for both. In a group chat or a membership chat, the current members write; blocking between two of them changes nothing there. A person who leaves a group chat or a shared thing stops seeing its chat. Before the first message in any chat the terms of use must be accepted (BR-SOC-007).
- **On violation:** Writing is not offered.
- **Source:** DEC-108, DEC-109, DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-001 to FR-CHT-003

### BR-CHT-005 — Free group chats

- **Rule:** The creator adds only their own friends, who need not be friends of each other; at most 10 people counting the creator. Being added needs no acceptance; the person is told. The creator names the chat (1–30 characters) and removes people; anyone can leave. When the creator leaves or deletes the profile, the longest-standing member takes over; with nobody left the chat is deleted.
- **On violation:** The change is refused.
- **Source:** DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-002

### BR-CHT-006 — Messages of a deleted user

- **Rule:** When a user deletes the profile, their messages stay for the other participants with author "Deleted user".
- **On violation:** —
- **Source:** DEC-110
- **Status:** confirmed
- **Applies to:** FR-CHT-001 to FR-CHT-003, FR-SET-010

### BR-CHT-007 — Order and time of messages

- **Rule:** A message gets its time and its place in the chat when it reaches the server, by the server's clock. Sending needs a connection (BR-XCT-009); offline, the messages already on the device can be read.
- **On violation:** —
- **Source:** DEC-110, DEC-111, DEC-128
- **Status:** confirmed
- **Applies to:** FR-CHT-006

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-110 | A connection for live messages is open only while a chat is open. | performance, battery |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-SOC-005 | Social | Blocking ends the one-to-one chat. |
| BR-STK-002 | Streaks | Messages make the chat streak. |
| BR-ACC-019 | Accounts | Outflows of a joint account appear in the membership chat. |
