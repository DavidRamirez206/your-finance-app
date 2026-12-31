# XCT — Cross-cutting: specification

> Detailed specification of the cross-cutting capabilities.
> Requirements: `../01-elicitation/domains/xct-cross-cutting.md`.

## 1. Overview

Capabilities every domain relies on: entering amounts as arithmetic expressions, confirming changes,
searching while typing, sharing cards as images, working offline and uploading pending changes in
order, contextual help, two languages, input limits and time zones.

## 2. Entities

### Pending change

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| position | Order in the queue | integer | yes | strictly increasing in creation order (BR-XCT-005) | — | system |
| kind | What changed | enum | yes | create, update, delete | — | system |
| target | Changed record (transaction, account, category, …) | reference | yes | — | — | system |
| recordedAt | Corrected device time of the change | datetime | yes | BR-XCT-007 | — | system |
| attempts | Upload attempts | integer | yes | 0–5 (BR-XCT-006) | 0 | system |
| state | Upload state | enum | yes | waiting, uploading, failed | waiting | system |
| failureReason | Why it failed | text | if failed | business rule or technical | — | system |

### Clock offset

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| offset | Server time − device time | duration | yes | measured at each contact with the server | 0 | system |
| measuredAt | When it was measured | datetime | yes | — | — | system |

## 3. States

### Pending change

```mermaid
stateDiagram-v2
    [*] --> Waiting: change made offline (or online before upload)
    Waiting --> Uploading: it is first in the queue and connectivity exists
    Uploading --> [*]: accepted by the server
    Uploading --> Waiting: technical error, attempts < 5
    Uploading --> Failed: rule rejected, or 5 attempts failed
    Failed --> Waiting: user edits and retries
    Failed --> [*]: user discards
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| Waiting | Uploading | queue head, online | previous items done | — |
| Uploading | — | server accepts | BR-XCT-008 | record becomes authoritative |
| Uploading | Waiting | network or server error | attempts < 5 | wait grows: 5 s, 30 s, 2 min, 10 min |
| Uploading | Failed | rule rejection, or 5th technical failure | — | notification (FR-XCT-007); queue stops (BR-XCT-005) |
| Failed | Waiting | user edits and retries | local validations pass | attempts reset to 0 |
| Failed | — | user discards | confirmation | local effects reverted; queue resumes |

## 4. Domain invariants

- BR-XCT-005 — Pending changes reach the server in creation order; nothing jumps a failed item.
- BR-XCT-008 — The server re-validates everything; its data is authoritative.
- BR-XCT-010 — Nothing is created, changed, deleted or discarded without explicit confirmation.
- BR-XCT-013 — Times are stored in UTC and shown in the device time zone.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| UploadFailed | a pending change becomes Failed | NOT (unsynced transactions type) |
| QueueDrained | the last pending change is accepted | — (pending marks disappear) |

## 6. Permissions

The queue and its contents belong to the device and user that made the changes.

## 7. Functional requirements

### FR-XCT-001 — Amount entry with arithmetic

**Description:** Any amount can be typed as an expression with + − × ÷, parentheses and decimals.

**Actor:** user · **Trigger:** entering an amount

**Preconditions**
- None.

**Main flow**
1. The user types digits, the user's separators (BR-XCT-002), operators and parentheses.
2. The system evaluates with usual precedence and shows the result (BR-XCT-001).
3. The user saves; the system rounds the result to two decimals (BR-XCT-003) and checks the field's bounds.
4. Clear empties the entry; delete removes the last character; cancel keeps the previous value; a new entry replaces the previous value.

**Alternative and error flows**
- **A1 — Invalid result** (BR-XCT-001): negative, out of bounds, division by zero or malformed → rejected with a message; the previous value stays.

**Postconditions**
- The field holds the rounded result.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| expression | text | yes | digits, separators, + − × ÷ ( ) | — | BR-XCT-001 |
| result | money | yes | field bounds (default > 0 and ≤ 999,999,999.99) | previous value | BR-XCT-001 |

**Acceptance criteria**

- **AC-XCT-001-01 — Precedence (BR-XCT-001)**
  Given an amount field
  When the user types 1,000 + 2,000 × 3
  Then the result is 7,000.00
- **AC-XCT-001-02 — Division by zero (BR-XCT-001)**
  Given an amount field holding 5,000.00
  When the user types 10 ÷ 0
  Then a message explains the error and the field keeps 5,000.00
- **AC-XCT-001-03 — Negative result (BR-XCT-001)**
  Given an amount field holding 5,000.00
  When the user types 100 − 250
  Then the result is rejected and the field keeps 5,000.00
- **AC-XCT-001-04 — Separators follow the setting (BR-XCT-002)**
  Given number format "1.234,56"
  When the user types 1.500,50 + 0,50
  Then the result is shown as 1.501,00
- **AC-XCT-001-05 — Rounding half away from zero (BR-XCT-003)**
  Given an amount field
  When the user types 10 ÷ 8
  Then the result is 1.25, and 1 ÷ 8 gives 0.13
- **AC-XCT-001-06 — Unbalanced parentheses (BR-XCT-001)**
  Given an amount field
  When the user types (2 + 3
  Then the expression is rejected as malformed

**Edge cases**
- A field whose bounds allow 0 (initial balance, item price) accepts a result of 0.00.
- Intermediate results are not rounded: 1 ÷ 3 × 3 gives 1.00.

**Assumptions**
- Rounding half away from zero (BR-XCT-003) is a team proposal.

**Traceability:** FR-XCT-001 · BR-XCT-001, BR-XCT-002, BR-XCT-003 · DEC-007, DEC-019 · SRC L32, L101, L111, L147

### FR-XCT-002 — Confirmations

**Description:** Every create, save, delete and cancel asks for explicit confirmation.

**Actor:** user · **Trigger:** any of those actions

**Preconditions**
- None.

**Main flow**
1. The user triggers the action.
2. The system asks to confirm it, naming the action and the item (BR-XCT-010).
3. On confirmation the action happens; otherwise nothing changes.

**Alternative and error flows**
- **A1 — Cancel an edit**: confirming the cancellation discards every unsaved change.
- **A2 — A new transaction** (BR-XCT-010): it is recorded without a confirmation; for 10 seconds the user can take it back, which deletes it.

**Postconditions**
- No partial saves.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| confirmation | yes/no | yes | — | — | BR-XCT-010 |

**Acceptance criteria**

- **AC-XCT-002-01 — Creation confirmed (BR-XCT-010)**
  Given a new tag "Trip" filled in
  When the user saves and declines the confirmation
  Then no tag is created and the form keeps its data
- **AC-XCT-002-02 — Cancellation confirmed (BR-XCT-010)**
  Given an account edit with two changed fields
  When the user cancels and confirms the cancellation
  Then the account keeps all its previous values
- **AC-XCT-002-03 — Settings applied at once (BR-XCT-010, DEC-166)**
  Given the notification settings, the advanced settings, the language choice, the appearance and the feminine theme
  When the user turns a notification type off, chooses another number format or language, or switches dark mode, the feminine theme or hide amounts
  Then the change is saved at once, without a confirmation
- **AC-XCT-002-04 — Any other setting asks to confirm (BR-XCT-010, DEC-166)**
  Given the reminder time of the planned payments, the month start day, the optional emails, the app lock or the profile icon
  When the user changes one of them and declines the confirmation
  Then nothing is saved
- **AC-XCT-002-05 — A new transaction taken back (BR-XCT-010, DEC-265)**
  Given a new expense filled in
  When the user saves it and takes it back
  Then it was recorded without a confirmation, it is deleted and the balance is the one before it
- **AC-XCT-002-06 — Something newer stops it (BR-XCT-010, BR-TRX-010)**
  Given an expense just recorded and another one recorded after it in the same account
  When the user takes the first one back
  Then it is refused and both stay
- **AC-XCT-002-07 — What another touch undoes is applied at once (BR-XCT-010, DEC-291)**
  Given the sounds turned on, a visible category and two accounts shown on the accounts card
  When the user turns the sounds off, hides the category or stops showing one of the accounts
  Then the change is saved at once, without a confirmation

**Traceability:** FR-XCT-002 · BR-XCT-010 · DEC-166, DEC-265, DEC-291 · SRC L32, L60, L114

### FR-XCT-003 — Search while typing

**Description:** Every search refreshes results on each keystroke and matches the typed text as a whole.

**Actor:** user · **Trigger:** typing in a search

**Preconditions**
- None.

**Main flow**
1. On each change of the query the system splits it into fragments at spaces and lists the items that contain every fragment in any of their searched texts, ignoring case and accents (BR-XCT-012).
2. Items keep the list's own order.

**Alternative and error flows**
- **A1 — No match**: an empty state says so.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 characters | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-XCT-003-01 — Fragment anywhere in the text (BR-XCT-012)**
  Given tags "Akira", "Takeaway", "Breakfast" and "Trip"
  When the user types "ak"
  Then "Akira", "Takeaway" and "Breakfast" are listed and "Trip" is not
- **AC-XCT-003-02 — Accents and case ignored (BR-XCT-012)**
  Given a tag "cafe" and a category "Educación"
  When the user types "CAFÉ", and then "EDUCACION"
  Then "cafe" is listed the first time and "Educación" the second
- **AC-XCT-003-03 — Every fragment, in any order (BR-XCT-012)**
  Given tags "Takeaway Ljubljana", "Takeaway" and "Ljubljana"
  When the user types "ak lj", and then "lj ak"
  Then only "Takeaway Ljubljana" is listed both times
- **AC-XCT-003-04 — Repeated spaces ignored (BR-XCT-012)**
  Given the tags of AC-XCT-003-03
  When the user types "ak  lj" with two spaces, or " ak lj "
  Then only "Takeaway Ljubljana" is listed
- **AC-XCT-003-05 — A fragment without matches (BR-XCT-012)**
  Given the tags of AC-XCT-003-03
  When the user types "ak zz"
  Then nothing is listed and the empty state says so

**Edge cases**
- Query of only spaces behaves as empty.
- One character already searches.

**Traceability:** FR-XCT-003 · BR-XCT-012 · DEC-024, DEC-092 · SRC L450

### FR-XCT-004 — Share as image

**Description:** A dashboard or statistics card can be shared as an image through the device's sharing options.

**Actor:** user · **Trigger:** sharing a card

**Preconditions**
- The card has content.

**Main flow**
1. The system renders an image of the card and its items as displayed, masking amounts if hide amounts is on (BR-XCT-011).
2. The system hands the image to the device's sharing options; the user picks the destination.

**Alternative and error flows**
- **A1 — Sharing cancelled**: nothing happens.

**Postconditions**
- No data leaves the device other than the image the user shares.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| card | reference | yes | a shareable card | — | BR-XCT-011 |

**Acceptance criteria**

- **AC-XCT-004-01 — Image with amounts (BR-XCT-011)**
  Given hide amounts off and the latest transactions card showing 5 items
  When the user shares the card
  Then the image shows the 5 items with their amounts
- **AC-XCT-004-02 — Image with hidden amounts (BR-XCT-011)**
  Given hide amounts on
  When the user shares the spending breakdown card
  Then the image shows categories with every amount masked

**Edge cases**
- Works offline.

**Traceability:** FR-XCT-004 · BR-XCT-011 · DEC-028 · SRC L1, L62, L195

### FR-XCT-005 — Work offline

**Description:** Everything except the operations of BR-XCT-009 works without connectivity.

**Actor:** user · **Trigger:** using the app offline

**Preconditions**
- The user signed in on this device at least once.

**Main flow**
1. The user records, edits or deletes data; the device validates it against its local data and applies it.
2. Each change is queued (FR-XCT-006) with its corrected time (BR-XCT-007).
3. Operations that need the server are not offered, with an explanation (BR-XCT-009).

**Alternative and error flows**
- **A1 — Online-only operation**: not offered offline.

**Postconditions**
- Local balances reflect pending changes, which are marked as pending.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-XCT-007, BR-XCT-009 |

**Acceptance criteria**

- **AC-XCT-005-01 — Record offline (BR-XCT-007)**
  Given the device offline with "Wallet" at 50,000.00
  When the user records an expense of 10,000.00
  Then "Wallet" shows 40,000.00 locally and the expense is marked pending
- **AC-XCT-005-02 — Online-only operation (BR-XCT-009)**
  Given the device offline
  When the user tries to invite someone to a shopping list
  Then the action is not available and the reason is explained
- **AC-XCT-005-03 — Corrected time (BR-XCT-007)**
  Given an offset of −120 seconds measured at the last contact (device ahead)
  When an expense is recorded offline at device time 10:02:00
  Then it is stored with time 10:00:00
- **AC-XCT-005-04 — Social and shared actions refused offline (BR-XCT-009)**
  Given Ana's device has no connection, holds her pending friend request from Luis and her shared list "Party"
  When she tries to accept the request, to block Luis or to add an item to "Party"
  Then each is refused at once with a message saying a connection is needed, nothing waits to be sent, and the request and the list stay readable
- **AC-XCT-005-05 — Key of the local data lost (BR-XCT-021)**
  Given a device whose key of the local data was invalidated or deleted, with 2 changes waiting to be uploaded
  When the app starts
  Then it does not close, the local data is created again and downloaded from the server, the 2 changes are lost and the user is told so
- **AC-XCT-005-06 — Local data protected with another key (BR-XCT-021)**
  Given local data that does not open with the key the device has
  When the app starts
  Then the same happens as in AC-XCT-005-05
- **AC-XCT-005-07 — Answer lost after saving (BR-XCT-009)**
  Given Ana adds "Milk" to a shared list and the server saves it, but its answer is lost on the way back
  When the device sends the same change again by itself with the same key
  Then the server answers the same, "Milk" is on the list once, and Ana is told it was saved
- **AC-XCT-005-08 — Connection drops before reaching the server (BR-XCT-009)**
  Given Ana records a transfer into the joint account "House" and the connection drops before it arrives
  When the connection returns within 20 seconds
  Then the device has sent it again by itself and it is recorded once; meanwhile Ana read that it was being sent
- **AC-XCT-005-09 — Retries run out (BR-XCT-009)**
  Given no answer comes for 20 seconds
  When the retries end
  Then nothing is queued, Ana reads that it was not saved and can try again; trying again sends the same change with the same key

**Edge cases**
- Signing out with pending changes asks for confirmation, warning that they will be lost.

**Traceability:** FR-XCT-005 · BR-XCT-007, BR-XCT-009, BR-XCT-021 · DEC-014, DEC-059, DEC-128, DEC-135, DEC-140

### FR-XCT-006 — Upload pending changes

**Description:** Pending changes go to the server one by one in creation order.

**Actor:** system · **Trigger:** connectivity available and the queue not empty

**Preconditions**
- None.

**Main flow**
1. The system takes the first pending change and uploads it.
2. The server re-validates it against its data (BR-XCT-008), including BR-XCT-007's time checks.
3. If accepted, the next change follows; pending marks disappear as changes are accepted.

**Alternative and error flows**
- **A1 — Technical error** (BR-XCT-006): retried with growing waits, up to 5 attempts.
- **A2 — Rule rejection or 5 failures** (BR-XCT-005, BR-XCT-006): the change becomes Failed and later changes wait (FR-XCT-007).

**Postconditions**
- Accepted changes are authoritative on every device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-XCT-005, BR-XCT-006, BR-XCT-008 |

**Acceptance criteria**

- **AC-XCT-006-01 — In order (BR-XCT-005)**
  Given pending expenses A (09:00) and B (09:05) recorded offline
  When connectivity returns
  Then A is uploaded and accepted before B is sent
- **AC-XCT-006-02 — Failure blocks the rest (BR-XCT-005)**
  Given pending A and B, and A is rejected
  When the queue runs
  Then B is not uploaded and stays pending
- **AC-XCT-006-03 — Retries (BR-XCT-006)**
  Given the server unreachable
  When the upload of A fails 5 times
  Then A becomes failed and the user is notified
- **AC-XCT-006-04 — Conflict with another device (BR-XCT-008)**
  Given "Wallet" at 50,000.00 on the server; phone 1 offline records an expense of 40,000.00; meanwhile phone 2 uploads an expense of 20,000.00
  When phone 1 reconnects
  Then its expense is rejected because "Wallet" would end at −10,000.00, and it becomes failed

**Edge cases**
- Rule rejections are not retried (BR-XCT-006).
- A pending change edited before upload is sent in its edited form, keeping its position.

**Assumptions**
- Number of retries and waits (BR-XCT-006) are team proposals.

**Traceability:** FR-XCT-006 · BR-XCT-005, BR-XCT-006, BR-XCT-008 · DEC-013, DEC-014, DEC-045 · SRC L178

### FR-XCT-007 — Handle failed uploads

**Description:** The user sees failed changes, why they failed, and can edit and retry or discard them.

**Actor:** user · **Trigger:** a change becomes Failed

**Preconditions**
- At least one failed change.

**Main flow**
1. The system notifies the user with the list of changes not uploaded (unsynced transactions type).
2. For each, the user sees the reason (for example "insufficient balance in Wallet").
3. The user edits and retries it, or discards it after confirming, with the changes that depend on it.
4. Discarding or succeeding resumes the queue (BR-XCT-005).

**Alternative and error flows**
- **A1 — Retry fails again**: it stays failed with the new reason.

**Postconditions**
- Discarded changes are reverted on the device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| action | enum | yes | retry after editing, discard | — | BR-XCT-005, BR-XCT-006 |

**Acceptance criteria**

- **AC-XCT-007-01 — Discard with what depends on it (BR-XCT-005, DEC-286)**
  Given "Wallet" with 100.00 on the server and four pending changes in this order: an income of 1,000.00, refused; an expense of 20.00; an expense of 900.00; an expense of 5.00
  When the user discards the income
  Then the user is told that the expense of 900.00 goes with it; after accepting, both are reverted, "Wallet" has 75.00 and the expenses of 20.00 and 5.00 are uploaded
- **AC-XCT-007-02 — Edit and retry (BR-XCT-005)**
  Given A, an expense of 40,000.00 rejected for insufficient balance where 30,000.00 is available
  When the user changes it to 30,000.00 and retries
  Then A is accepted and the queue continues
- **AC-XCT-007-03 — Notification after retries (BR-XCT-006)**
  Given A failed after 5 technical errors
  When it becomes failed
  Then the user receives one notification listing A
- **AC-XCT-007-04 — The list changed (BR-XCT-005, DEC-286)**
  Given a refused income and the list of what goes with it already shown to the user
  When another expense that needs that income is recorded before the user accepts
  Then nothing is discarded and the user is asked again with the new list

**Edge cases**
- What only the server can know (for example, that another device spent the money meanwhile) does not add a change to the list: that change is sent and, if it is refused, the user decides on it then.
- A debit card that a refused change creates is not a reason to discard what was paid with it (BR-TRX-028).
- The notification is an event notification (BR-NOT-006): one each time a change becomes failed, also after a retry fails again. It is raised on the device, follows the unsynced transactions type (BR-NOT-002), and its inbox entry exists only on that device.

**Traceability:** FR-XCT-007 · BR-XCT-005, BR-XCT-006, BR-NOT-006 · DEC-014, DEC-086, DEC-286

### FR-XCT-008 — Contextual help

**Description:** Fields, sections, statistics cards and non-obvious features explain themselves.

**Actor:** user · **Trigger:** looking at or opening the explanation

**Preconditions**
- None.

**Main flow**
1. Each form field shows a short description of what it represents.
2. Each statistics card and non-obvious feature offers a longer explanation on request.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-XCT-008-01 — Field description**
  Given the account creation form
  When the user looks at "Exclude from statistics"
  Then a short description explains that the account will not count in statistics
- **AC-XCT-008-02 — Statistics explanation**
  Given the cash flow trend card
  When the user asks for its explanation
  Then it explains the bars (income, expenses) and the line (net cash flow)

**Edge cases**
- Explanations are translated with the rest of the app.

**Traceability:** FR-XCT-008 · SRC L58, L206

### FR-XCT-009 — Two languages

**Description:** The app, its default data and its notifications exist in English and Spanish.

**Actor:** user · **Trigger:** choosing a language (FR-AUT-011)

**Preconditions**
- None.

**Main flow**
1. On first launch the app is in English.
2. Changing the language re-renders every text immediately, keeping the current position (BR-SET-001).

**Alternative and error flows**
- None.

**Postconditions**
- Default categories always follow the language (BR-CAT-007).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| language | enum | yes | English, Spanish | English | BR-SET-001 |

**Acceptance criteria**

- **AC-XCT-009-01 — First launch**
  Given a fresh installation on a device set to Spanish
  When the app opens for the first time
  Then it is in English
- **AC-XCT-009-02 — Switch without losing data (BR-SET-001)**
  Given a half-filled expense form
  When the user switches to Spanish
  Then the form is in Spanish with its data intact

**Edge cases**
- User-written names are never translated.

**Traceability:** FR-XCT-009 · BR-SET-001 · SRC L276, L448

### FR-XCT-010 — Input validation and limits

**Description:** Every input is validated and every text field has a maximum length.

**Actor:** system · **Trigger:** any input

**Preconditions**
- None.

**Main flow**
1. Text fields trim leading and trailing spaces and enforce their maximum, counting spaces (BR-XCT-004).
2. The same limits are enforced again by the server (BR-XCT-008).

**Alternative and error flows**
- **A1 — Over the limit**: further characters cannot be entered; server-side, the change is rejected.

**Postconditions**
- No stored text exceeds its limit.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| names and titles | text | — | 30 | — | BR-XCT-004 |
| person names | text | — | 50 | — | BR-XCT-004 |
| notes and descriptions | text | — | 500 | — | BR-XCT-004 |
| search queries | text | — | 100 | — | BR-XCT-004 |
| any text | text | — | NFC; code points; allowed characters | — | BR-XCT-018, BR-XCT-019, BR-XCT-020 |

**Acceptance criteria**

- **AC-XCT-010-01 — Default name limit (BR-XCT-004)**
  Given a budget name field
  When the user types 31 characters
  Then only 30 are kept
- **AC-XCT-010-02 — Spaces count and trimming (BR-XCT-004)**
  Given a tag name "  Trip  "
  When it is saved
  Then it is stored as "Trip" (4 characters)
- **AC-XCT-010-03 — Emoji and symbols are accepted (BR-XCT-018, BR-XCT-020)**
  Given the names "<3", "</3", "a < b", "x->y", "<<", "Rent & bills", "data: 5 GB", "👨‍👩‍👧", "👩‍💻", "🏳️‍🌈", "❤️", "1️⃣", "👍🏽", "🇨🇴", "🏴󠁧󠁢󠁳󠁣󠁴󠁿" and "café"
  When each is saved as a name or a note, on the device or on the server
  Then it is accepted and stored as written
- **AC-XCT-010-04 — One accent, two spellings (BR-XCT-019)**
  Given "café" typed as "é" (U+00E9) and as "e" + U+0301
  When each is saved
  Then both are stored identically, in NFC, with 4 characters, and the second is a duplicate name of the first
- **AC-XCT-010-05 — Line breaks (BR-XCT-020)**
  Given a text of two lines
  When it is saved as a note or a description
  Then it is accepted with its line break
  And when it is saved as a name, it is refused with the message that a name fits on one line
- **AC-XCT-010-06 — Code is refused (BR-XCT-018)**
  Given "<b>hola</b>", "<script>", "java\tscript:", "ｊａｖａｓｃｒｉｐｔ:", "&#60;b&#62;", a text with U+202E or with U+0000
  When it is saved in any text, on the device or on the server
  Then it is refused, nothing is saved and the message says the text cannot contain code or web tags
- **AC-XCT-010-07 — Invisible characters in names (BR-XCT-020)**
  Given the name "Comida" followed by U+200B
  When it is saved
  Then it is refused with the message that the name has hidden characters
- **AC-XCT-010-08 — Blank name (BR-XCT-020)**
  Given a name of only spaces, or of spaces and U+200B
  When it is saved
  Then it is refused as empty
- **AC-XCT-010-09 — Length in code points (BR-XCT-019)**
  Given a note of exactly 500 code points with emoji
  When it is checked
  Then it is accepted, and one more code point is refused
- **AC-XCT-010-10 — Cut by whole graphemes (BR-XCT-019)**
  Given a text that ends in 👨‍👩‍👧, cut right at that emoji
  When the cut text is shown
  Then the emoji is either whole or left out, and no � appears
- **AC-XCT-010-11 — Full-width script address (BR-XCT-018)**
  Given the text "ｊａｖａｓｃｒｉｐｔ:alert(1)"
  When it is saved
  Then it is refused; a text with full-width letters that is not code is stored with its full-width letters
- **AC-XCT-010-12 — Null character on the server (BR-XCT-020)**
  Given a request whose body or query has U+0000
  When the server receives it
  Then it answers 400 with a message, never 500, and stores nothing

**Edge cases**
- Text pasted beyond the limit is cut at the limit, at a whole grapheme (BR-XCT-019).

**Assumptions**
- The limit values (BR-XCT-004) are team proposals.

**Traceability:** FR-XCT-010 · BR-XCT-004, BR-XCT-018, BR-XCT-019, BR-XCT-020 · DEC-023, DEC-034, DEC-132, DEC-133 · SRC L444

### FR-XCT-011 — Understandable messages

**Description:** Every outcome and every failure reaches the user as a plain message in their language, never as a code.

**Actor:** system · **Trigger:** a change saved or refused, a notification, a failure

**Preconditions**
- None.

**Main flow**
1. A change saved on the device is reported as done at once, without waiting for the server (BR-XCT-017).
2. A refused change or an invalid input is reported with a message that names the field or the thing as the user knows it and says why (BR-XCT-017).

**Alternative and error flows**
- **A1 — Server unreachable for an operation that needs it** (BR-XCT-009): the message says the server cannot be reached and that the user can try again.
- **A2 — Unexpected error**: the message says the change could not be saved and that nothing was lost.

**Postconditions**
- The user never sees an identifier, a rule or error code, a technical name or exception text.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| message text | text | yes | both languages; no identifiers or codes | — | BR-XCT-017 |

**Acceptance criteria**

- **AC-XCT-011-01 — Invalid email (BR-XCT-017)**
  Given a registration with the email "ana@"
  When the user tries to continue
  Then the message says the email is not valid, next to the email, without any code
- **AC-XCT-011-02 — Saved without waiting for the server (BR-XCT-017)**
  Given the server cannot be reached
  When the user records an expense of 50,000 and confirms
  Then it is reported as saved at once and the account balance already shows it
- **AC-XCT-011-03 — No codes in any message (BR-XCT-017)**
  Given every message and notification text in English and Spanish
  When they are checked
  Then none contains an identifier, a rule or error code, a technical name or a placeholder left unfilled
- **AC-XCT-011-04 — Server unreachable (BR-XCT-009, BR-XCT-017)**
  Given no connectivity
  When the user links a counterparty to the username "ana.p"
  Then the message says the server cannot be reached and the user can try again

**Edge cases**
- A message about a thing the user named shows that name (for example the account name), never its identifier.

**Traceability:** FR-XCT-011 · BR-XCT-017, BR-XCT-009 · DEC-087 · SRC L446

### FR-XCT-012 — Changes of others reach the device

**Actor:** system · **Trigger:** a change to something shared

**Main flow**
1. The server tells the other members' devices that there are changes, without text.
2. Each device downloads the change feed; the screens show the new data.

**Alternative and error flows**
- **A1 — Notice lost**: the device still syncs on opening, after uploading its changes, and every 12 hours.

**Acceptance criteria**

- **AC-XCT-012-01 — Notice and download (BR-NOT-008)**
  Given Ana and Luis share the list "Party" and Luis's app is in the background with a connection
  When Ana adds an item
  Then Luis's device receives a notice without text and downloads the change without Luis doing anything
- **AC-XCT-012-02 — No periodic polling (DEC-115)**
  Given Luis's app is open for an hour and nothing changes
  When its calls to the server are counted
  Then it made no periodic change-feed request
- **AC-XCT-012-03 — Safety net (DEC-115)**
  Given a notice that never arrived
  When 12 hours pass in the background, or Luis opens the app
  Then the device syncs

**Traceability:** FR-XCT-012 · BR-NOT-008 · DEC-115

### FR-XCT-013 — Lessons about money

**Description:** Short explanations of the ideas behind the app.

**Actor:** user · **Trigger:** opening the lessons

**Preconditions**
- None.

**Main flow**
1. The user chooses a lesson and reads its explanation and its example.
2. The user can go to the part of the app that uses it.

**Acceptance criteria**

- **AC-XCT-013-01 — Read and go**
  Given the lessons
  When the user chooses each one
  Then its explanation and example are shown in the language of the app, one lesson at a time, with a way to the part of the app that uses it
- **AC-XCT-013-02 — The examples add up as the app does (DEC-327)**
  Given the lessons of the available money, the credit card, the interest and the net worth
  When the app computes their examples with its own rules
  Then it gets the results they show: 350.00 available; installments with 6.00, 4.00 and 2.00 of interest, 312.00 in all; 20.00 of interest and 80.00 of principal; and a net worth of 1,800.00

**Traceability:** FR-XCT-013 · DEC-240, DEC-327
