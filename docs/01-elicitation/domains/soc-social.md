# SOC — Social: search, profile, friends and safety

> Requirements catalog for the social domain.
> Source: decisions of the product owner (DEC-108, DEC-109); the client meeting notes do not cover it.

## Scope

A "Social" section where users find each other, become friends, see each other's public profile,
block and report. Friendship is the condition to chat (CHT) and to share (SHR). Blocking, reporting
and accepting terms of use are required by the Google Play policy on user-generated content.

## Functional requirements

### FR-SOC-001 — Search users

- **Statement:** The user can search other users by name or username.
- **Source:** DEC-108, DEC-092
- **Status:** confirmed
- **Rules:** BR-SOC-001

### FR-SOC-002 — See a public profile

- **Statement:** The user can see the public profile of another user they found or know.
- **Source:** DEC-108, DEC-111
- **Status:** confirmed
- **Rules:** BR-SOC-002

### FR-SOC-003 — Send or cancel a friend request

- **Statement:** The user can send a friend request to another user and cancel it while it is pending.
- **Source:** DEC-108
- **Status:** confirmed
- **Rules:** BR-SOC-003

### FR-SOC-004 — Accept or decline a friend request

- **Statement:** The user can accept or decline a friend request they received; accepting makes both users friends.
- **Source:** DEC-108
- **Status:** confirmed
- **Rules:** BR-SOC-003

### FR-SOC-005 — Remove a friend

- **Statement:** The user can remove a friend, after confirming.
- **Source:** DEC-108
- **Status:** confirmed
- **Rules:** BR-SOC-004, BR-XCT-010

### FR-SOC-006 — Block or unblock a user

- **Statement:** The user can block another user, after confirming, and unblock them later.
- **Source:** DEC-109
- **Status:** confirmed
- **Rules:** BR-SOC-005

### FR-SOC-007 — Report a user or a message

- **Statement:** The user can report another user or a message, choosing a reason.
- **Source:** DEC-109
- **Status:** confirmed
- **Rules:** BR-SOC-006

### FR-SOC-008 — Accept the terms of use

- **Statement:** The user can use the chat only after accepting the terms of use.
- **Source:** DEC-109, DEC-127
- **Status:** confirmed
- **Rules:** BR-SOC-007
- **Note:** The text is a draft until the client approves it (Q-SET-003).

## Business rules

### BR-SOC-001 — Search

- **Rule:** The query is split into fragments at spaces; a user matches when every fragment is a substring, in any order, of their first name, last name or username, ignoring case and accents (DEC-092). One character already searches. Results come in pages of 20, ordered by username; a user can make at most 30 searches per minute. The searcher, users they blocked and users who blocked them never appear. A result shows only public profile fields (BR-SOC-002).
- **On violation:** Over the limit, the search is refused until the minute passes.
- **Source:** DEC-108, DEC-092
- **Status:** confirmed
- **Applies to:** FR-SOC-001

### BR-SOC-002 — Public profile

- **Rule:** Other users see only: profile photo (or profile icon), first and last name, username, and the personal streak as two numbers, current and best (BR-STK-001). Never financial data, email, country or friends. A blocked user, either way, sees no profile.
- **On violation:** —
- **Source:** DEC-108, DEC-111
- **Status:** confirmed
- **Applies to:** FR-SOC-002

### BR-SOC-003 — Friend requests

- **Rule:** At most one pending request exists between two users. A request cannot be sent to a friend, to oneself, or between users where either blocked the other. Declining is not told to the sender; they only see the request is no longer pending, and can send another 7 days after the decline. Accepting creates the friendship for both. A new request is notified to its receiver and an acceptance to the sender.
- **On violation:** The request is refused.
- **Source:** DEC-108
- **Status:** confirmed
- **Applies to:** FR-SOC-003, FR-SOC-004

### BR-SOC-004 — Ending a friendship

- **Rule:** Removing a friend ends the friendship for both. What they already share goes on and each can leave it. Their one-to-one chat becomes read-only and its streak ends; new invitations between them are refused.
- **On violation:** —
- **Source:** DEC-108
- **Status:** confirmed
- **Applies to:** FR-SOC-005

### BR-SOC-005 — Blocking

- **Rule:** Blocking ends the friendship (BR-SOC-004), cancels pending friend requests and invitations between both, and from then on neither can find the other in search, see their profile, send them a request or write to them one to one. Group chats and shared things both take part in are not affected: both still see each other's messages there. Unblocking does not restore the friendship.
- **On violation:** —
- **Source:** DEC-109
- **Status:** confirmed
- **Applies to:** FR-SOC-006

### BR-SOC-006 — Reports

- **Rule:** A report names a user or a message, of any chat (one-to-one, free group or membership), and one reason: spam; harassment or bullying; sexual or violent content; impersonation; other. A text of up to 500 characters is optional, also for "other". A report of a message keeps the message's text as it was when reported, even if it is edited or deleted later. Reports are stored for review by the product owner; the reported user is not told.
- **On violation:** The report is not saved.
- **Source:** DEC-109, DEC-118
- **Status:** confirmed
- **Applies to:** FR-SOC-007

### BR-SOC-007 — Terms of use before the chat

- **Rule:** The first time the user opens the chat, the terms of use are shown in the app's language and must be accepted; the chat stays unavailable until they are. The acceptance and the version of the terms are stored with the user. A new version of the terms asks again.
- **On violation:** The chat is not available.
- **Source:** DEC-109, DEC-127
- **Status:** confirmed
- **Note:** The text is a draft until the client approves it (Q-SET-003).
- **Applies to:** FR-SOC-008

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-108 | Search exposes only public profile fields and is rate-limited. | privacy, security |
| DEC-109 | Blocking, reporting and terms of use meet the Google Play user-generated content policy. | compliance |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-STK-001 | Streaks | The personal streak is part of the public profile. |
| BR-SHR-003 | Sharing | Only friends are invited. |
| FR-CPT-005 | Counterparties | Counterparties are linked to friends. |
