# XCT — Cross-cutting

> Requirements catalog for cross-cutting capabilities.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Capabilities shared by every domain: amount entry with arithmetic, confirmations, search, sharing as
image, offline operation and synchronization, contextual help, the two languages, input limits and time
handling.

## Functional requirements

### FR-XCT-001 — Amount entry with arithmetic

- **Statement:** Wherever an amount is entered, the user can type it as an arithmetic expression with addition, subtraction, multiplication, division, parentheses and decimals, see the result, clear the entry, delete the last character, and save or cancel. Entering a new value replaces the previous one.
- **Source:** SRC L32, L101, L111, L147
- **Status:** confirmed
- **Rules:** BR-XCT-001, BR-XCT-002, BR-XCT-003
- **Screen notes:** UI-XCT-001, UI-TRX-005

### FR-XCT-002 — Confirmations

- **Statement:** The system shall ask the user to confirm before creating, saving changes to, deleting or cancelling the creation or editing of any data, except a new transaction, which can be taken back right after recording it.
- **Source:** SRC L32, L60, L114; DEC-265
- **Status:** confirmed
- **Rules:** BR-XCT-010
- **Screen notes:** UI-XCT-005

### FR-XCT-003 — Search while typing

- **Statement:** Every search shows results as the user types.
- **Source:** SRC L450
- **Status:** confirmed
- **Rules:** BR-XCT-012

### FR-XCT-004 — Share as image

- **Statement:** The user can share a dashboard or statistics card as an image of the card and its items, through any sharing option of the device.
- **Source:** SRC L1, L62, L195
- **Status:** confirmed
- **Rules:** BR-XCT-011

### FR-XCT-005 — Work offline

- **Statement:** The user can use the app without connectivity: record, edit and delete transactions and the other operations that do not need the server (BR-XCT-009), with changes kept on the device until uploaded.
- **Source:** DEC-014
- **Status:** confirmed
- **Rules:** BR-XCT-007, BR-XCT-009

### FR-XCT-006 — Upload pending changes

- **Statement:** When connectivity returns, the system shall upload unsynced transactions and other pending changes in the order they were made, and show which ones are still pending.
- **Source:** SRC L178; DEC-013, DEC-014
- **Status:** confirmed
- **Rules:** BR-XCT-005, BR-XCT-006, BR-XCT-008

### FR-XCT-007 — Handle failed uploads

- **Statement:** When an upload keeps failing, the system shall notify the user with the list of items not uploaded; for each one the user can see why it failed, edit and retry it, or discard it.
- **Source:** DEC-014
- **Status:** confirmed
- **Rules:** BR-XCT-005, BR-XCT-006
- **Depends on:** FR-NOT-003

### FR-XCT-008 — Contextual help

- **Statement:** Every form field and section, every statistics card and other non-obvious feature offers a short explanation of what it represents.
- **Source:** SRC L58, L206
- **Status:** confirmed
- **Screen notes:** UI-XCT-007

### FR-XCT-009 — Two languages

- **Statement:** The whole app, including default data such as categories and notifications, is available in English and Spanish.
- **Source:** SRC L276, L448
- **Status:** confirmed
- **Depends on:** FR-AUT-011

### FR-XCT-010 — Input validation and limits

- **Statement:** The system shall validate every input and enforce a maximum length on every text field.
- **Source:** SRC L444; DEC-023
- **Status:** confirmed
- **Rules:** BR-XCT-004, BR-XCT-018, BR-XCT-019, BR-XCT-020

### FR-XCT-011 — Understandable messages

- **Statement:** The system shall tell the user the outcome of every change and every failure, including invalid input, with a message in the user's language that describes what happened and, for a failure, what the user can do.
- **Source:** DEC-087; SRC L446
- **Status:** confirmed
- **Rules:** BR-XCT-017
- **Screen notes:** UI-XCT-008

### FR-XCT-012 — Changes of others reach the device

- **Statement:** The system shall bring to a member's device the changes other people make to what they share, without the device asking periodically: the device syncs when the app opens, when the server tells it there are changes, after uploading its own changes and, as a safety net, every 12 hours.
- **Source:** DEC-115
- **Status:** confirmed
- **Rules:** BR-NOT-008

### FR-XCT-013 — Lessons about money

- **Statement:** The user can read short lessons about the ideas behind the app: available money, transfers, importance of expenses, budgets, planned payments, an emergency cushion, saving, credit cards, interest, borrowing and net worth. Each has an explanation, which says what counts and what does not, an example with its whole sum, and a way to the part of the app that uses it.
- **Source:** DEC-240, DEC-327
- **Status:** confirmed
- **Screen notes:** UI-XCT-011

## Business rules

### BR-XCT-001 — Evaluating amount expressions

- **Rule:** Operators: +, −, ×, ÷ and parentheses, with the usual precedence. The result must be within the field's bounds (by default greater than 0 and at most 999,999,999.99). Results that are negative, out of bounds, a division by zero, or a malformed expression are rejected with a message and the previous value is kept.
- **On violation:** As stated.
- **Source:** SRC L32, L101; DEC-007
- **Status:** confirmed
- **Applies to:** FR-XCT-001

### BR-XCT-002 — Separators follow the number format

- **Rule:** Amount input and display use the thousands and decimal separators of the user's number format (BR-SET-003); changing the setting changes both immediately.
- **On violation:** —
- **Source:** SRC L32, L427; DEC-019
- **Status:** confirmed
- **Applies to:** FR-XCT-001, FR-SET-004

### BR-XCT-003 — Rounding

- **Rule:** Calculated amounts (expressions, conversions, interest, averages) are rounded to two decimals, half away from zero, only when stored or shown, never in intermediate steps.
- **On violation:** —
- **Source:** DEC-007
- **Status:** assumed
- **Assumption:** The rounding method is a team proposal.
- **Applies to:** FR-XCT-001

### BR-XCT-004 — Default text limits

- **Rule:** Unless a domain sets another limit: names and titles 30 characters, person names 50, notes and descriptions 500, search queries 100. Limits count spaces. Leading and trailing spaces are removed before validating. A "character" is a Unicode code point, counted after NFC normalization (BR-XCT-019, DEC-133): the same measure on the device, on the server and in the database (`char_length`).
- **On violation:** Longer input cannot be entered.
- **Source:** SRC L444; DEC-023, DEC-034
- **Status:** assumed
- **Assumption:** The values are team proposals; that every field has a limit and that spaces count are decided.
- **Applies to:** FR-XCT-010, FR-TRX-005

### BR-XCT-005 — Upload order and blocking

- **Rule:** Pending changes are uploaded one by one in the order they were made. If one fails, the following ones wait. Discarding or successfully retrying the failed one lets the queue continue. A pending change can be edited before it is uploaded. Editing something whose creation was refused corrects that creation. Discarding a change also discards the pending changes that depend on it, which the user sees before accepting: the ones that use something it creates and the ones that spend money that would not be there without it. The others stay. After discarding, the device holds what the server has.
- **On violation:** —
- **Source:** DEC-014, DEC-285, DEC-286
- **Status:** confirmed
- **Notes:** Editing pending changes is a team proposal.
- **Applies to:** FR-XCT-006, FR-XCT-007

### BR-XCT-006 — Retries

- **Rule:** A failed upload is retried automatically up to 5 times with increasing waits; then the user is notified (unsynced transactions notification type). Rejections by business rules are not retried: the user is notified at once. The 5 attempts are those of one sync: each fresh one (app in the foreground, a new change, the connection back or the safety sync) starts them again, and puts a change stopped by technical failures back in the queue, with the same command id (DEC-187).
- **On violation:** —
- **Source:** DEC-014, DEC-187
- **Status:** assumed
- **Assumption:** The number of retries and the immediate notice for rule rejections are team proposals.
- **Applies to:** FR-XCT-006, FR-XCT-007

### BR-XCT-007 — Time of offline transactions

- **Rule:** A transaction recorded offline keeps the time at which the user recorded it, not the upload time; that time is never entered by the user. The device records its clock corrected by the offset to the server clock measured at its last contact with the server, and the server also stores the time it received the transaction. A recorded time later than the receipt time, or earlier than the latest transaction already stored for the same account, makes the upload fail (BR-XCT-008). To keep that from happening when the device clock is behind, the device records a transaction with the later of its corrected clock and the latest recorded time of each account the transaction affects.
- **On violation:** As stated.
- **Source:** SRC L116; DEC-010, DEC-014, DEC-059, DEC-078
- **Status:** confirmed
- **Assumption:** Recording with the time of the latest transaction when the device clock is behind is a team proposal (DEC-078, status `assumed`).
- **Applies to:** FR-XCT-005, BR-TRX-007

### BR-XCT-008 — The server decides

- **Rule:** The server holds the authoritative data and re-validates every uploaded change. A change that breaks a rule against the server's data (for example, the transaction is no longer the latest of its account, or the balance became insufficient because another device uploaded first) fails and goes to failed-upload handling.
- **On violation:** As stated.
- **Source:** DEC-014, DEC-045
- **Status:** confirmed
- **Applies to:** FR-XCT-006, FR-AUT-013

### BR-XCT-009 — Operations that need connectivity

- **Rule:** These operations require connectivity: registration, login, password recovery, email change, username change, setting or removing the profile photo, data deletion, refreshing exchange rates; searching users and opening another user's profile, even one whose public fields the device holds; every friend action (sending, answering or cancelling a request, unfriending, blocking, unblocking, reporting, accepting the terms of use); every chat action (sending, editing or deleting a message, creating or changing a group chat); and every action on a shared thing (invitations, membership, transactions of joint accounts, changes to shared lists, groups, goals and fixed expenses). Offline, the chat messages, friends and shared things already on the device stay readable. Everything else works offline.
- **On violation:** The operation is refused on the device before anything is sent, with a message saying a connection is needed (BR-XCT-017); nothing is kept to be sent later. A change sent whose answer does not come is sent again by itself with the same idempotency key for at most 20 seconds; after that it is reported as not saved, with the option to try again, and it is never queued (DEC-140).
- **Source:** DEC-014, DEC-061, DEC-128, DEC-140
- **Status:** confirmed
- **Applies to:** FR-XCT-005

### BR-XCT-010 — Confirmation rules

- **Rule:** Creating, saving changes, deleting and cancelling a creation or edit each require explicit confirmation. Cancelling discards every unsaved change; nothing is saved partially. Closed list of exceptions, applied at once (DEC-166, DEC-291): turning a notification type on or off (not its reminder time), the number format, the language, the dark mode, the feminine theme with its variant and text color, hiding amounts, the sounds, showing or hiding a category or subcategory (BR-CAT-006), and the accounts shown on the accounts card (FR-HOM-008). Every other setting asks to confirm. A new income, expense, transfer or cash advance, and the money that comes back from an expense, is recorded at once and for 10 seconds can be taken back, which deletes it with the rules of any deletion (BR-TRX-010) (DEC-265).
- **On violation:** —
- **Source:** SRC L32, L60, L114; DEC-166, DEC-229, DEC-265, DEC-291
- **Status:** confirmed
- **Applies to:** FR-XCT-002

### BR-XCT-011 — Shared images and hide amounts

- **Rule:** An image shared from a card shows the card's items as they are currently displayed; if hide amounts is on, its amounts are masked.
- **On violation:** —
- **Source:** SRC L1; DEC-028
- **Status:** confirmed
- **Applies to:** FR-XCT-004, FR-HOM-013, FR-STA-002

### BR-XCT-012 — Search matching

- **Rule:** The query is split into fragments at spaces; repeated spaces and empty fragments are ignored. A result matches when every fragment is contained, as a substring ignoring letter case and accents, in at least one of its searched texts; fragments may appear in any order and in different texts. A query of one character already searches; a query without fragments matches everything. Results keep the list's own order and refresh as the user types.
- **On violation:** —
- **Source:** SRC L64, L450; DEC-024, DEC-092
- **Status:** confirmed
- **Applies to:** FR-XCT-003, FR-TRX-014, FR-ACC-007, FR-TAG-002, FR-CPT-002, FR-PLN-002

### BR-XCT-013 — Time zone

- **Rule:** Times are stored in UTC and shown, together with every day, week, month and year boundary, in the device's time zone.
- **On violation:** —
- **Source:** DEC-010
- **Status:** confirmed
- **Applies to:** BR-TRX-007, BR-TRX-020

### BR-XCT-014 — Icons are part of the app

- **Rule:** Every icon the app shows (categories, accounts and account types, goals, profile icons, notifications and the rest) is included in the app and available offline; stored data keep only the icon's identifier.
- **On violation:** —
- **Source:** DEC-062
- **Status:** confirmed
- **Applies to:** FR-CAT-009, FR-AUT-010, FR-GOL-001

### BR-XCT-015 — Icons follow the theme

- **Rule:** All icons have a neutral version and a feminine version; the app shows the versions of the current theme, and switching the theme changes all icons at once. Stored data keep the same identifier whatever the theme.
- **On violation:** —
- **Source:** DEC-063
- **Status:** confirmed
- **Applies to:** FR-SET-002, FR-CAT-009

### BR-XCT-016 — Text on chosen colors

- **Rule:** Text and symbols drawn on a color the user chose (accounts, tags, goals, groups) are white when the color is dark or strong and black when it is light or pastel. Colors of the default palettes have their text color chosen by design (UI-SET-005). For any other color, chosen with the color picker or typed as a code, the color is light when its relative luminance, as defined by WCAG 2, is above 0.30, and dark otherwise. The color choice previews the result live, only the color is stored, and the text color is always derived from it, so it is the same on every device and in both themes. Text on colored fills is semibold. The same rule applies to the app's own colored fills.
- **On violation:** —
- **Source:** DEC-067, DEC-068, DEC-069, DEC-070
- **Status:** assumed
- **Assumption:** White on dark and black on light, the live preview, deriving the text color and the palette's chosen text colors are decided (DEC-068, DEC-069); the 0.30 threshold and semibold text are team proposals. For custom colors black text has at least 7:1 contrast and white text at least 3:1. Some palette colors with white text by design (amber, yellow and lime in the neutral palette; most feminine colors, provisionally, Q-SET-002) stay at 1.6:1 to 2.5:1.
- **Applies to:** FR-ACC-003, FR-TAG-001, FR-GOL-001, FR-GRP-001

### BR-XCT-017 — Content of messages

- **Rule:** A message to the user (notification, success or error) never contains identifiers, rule or error codes, technical names, exception text or values the user cannot interpret; it names things as the user knows them (the account, category or counterparty names, amounts in the user's number format). An invalid input says which field is wrong and why (empty, too long, wrong format, out of range). A change saved on the device is reported as done without waiting for the server. When the server cannot be reached for an operation that needs it (BR-XCT-009), the message says so and that the user can try again; when an unexpected error happens, the message says the change could not be saved and nothing was lost.
- **On violation:** —
- **Source:** DEC-087
- **Status:** confirmed
- **Applies to:** FR-XCT-011, FR-XCT-007, FR-XCT-010, every FR that saves a change or sends a notification

### BR-XCT-018 — Texts never carry code

- **Rule:** Every text the user writes (names, descriptions, notes, report texts, profile names) is refused, never silently changed, when it contains: `<` followed by a letter; `</`, `<?` followed by a letter; `<!` followed by a letter, `-` or `[` (a tag, comment, declaration or CDATA of HTML or XML); `javascript:`, `vbscript:` or `data:text/html`, also with spaces, a different letter case or full-width letters in between (checked on an NFKC copy that is never stored); a numeric character reference (`&#60;`, `&#x3c;`); or a character refused by BR-XCT-020 for every kind of text. "<3", "</3", "a < b", "x->y", "<<", "Rent & bills" and "data: 5 GB" are allowed. The device and the server apply the same check. Emails also refuse `<` and `>`. This refusal is an extra layer: the main protection is that texts are always shown as plain text (UI-XCT-010).
- **On violation:** The change is refused and nothing is saved; the message says the text cannot contain code or web tags.
- **Source:** DEC-132, DEC-133
- **Status:** confirmed
- **Applies to:** every FR that stores a text written by the user; FR-SOC-007

### BR-XCT-019 — Normalizing, measuring and cutting texts

- **Rule:** Every text is normalized to Unicode NFC and trimmed before it is checked, compared and stored, on the device and on the server, so "é" typed as one character or as "e" + U+0301 is the same text and the same name. Lengths are counted in code points (👨‍👩‍👧 counts 5), as PostgreSQL's `char_length` does; the counter shown to the user uses the same measure. Wherever a text is shortened (plan names, notification and chat previews, search queries), the cut ends at the last whole grapheme that fits: never inside an emoji sequence, a surrogate pair or a letter with its accents. The accent-free search form (BR-XCT-012) is only an internal search key: it is never shown, and never replaces the stored text.
- **On violation:** —
- **Source:** DEC-133
- **Status:** confirmed
- **Applies to:** FR-XCT-010, FR-XCT-003, BR-PLN-014

### BR-XCT-020 — Characters a text may contain

- **Rule:** Checked code point by code point, with an explicit list (never whole Unicode categories, so emoji sequences keep working). Every text refuses: C0 controls U+0000–U+001F (line break and tab allowed in notes, descriptions and report texts), U+007F, C1 controls U+0080–U+009F, and the direction overrides U+202A–U+202E and U+2066–U+2069. Names (one line: names of accounts, categories, tags, counterparties, profiles, lists, groups, titles, product names) also refuse: a line break or tab (own reason, "line_break"); U+200B, U+2060, U+FEFF and U+00AD; U+200D and U+FE0F outside an emoji sequence; U+20E3 without a keycap base; tag characters U+E0020–U+E007F outside a flag sequence that starts with U+1F3F4 and ends with U+E007F ("invisible"). A name of only spaces or invisible characters is empty. A text with U+0000 that reaches the server through any path is refused as a bad request (400), never stored. Usernames stay limited to ASCII letters, digits, dot and underscore (BR-AUT-007), so letters of other alphabets that look alike cannot pass for another user.
- **On violation:** The change is refused and nothing is saved; the message says the name must fit on one line, or that it has hidden characters, or (control and direction characters) the BR-XCT-018 message.
- **Source:** DEC-133
- **Status:** confirmed
- **Applies to:** FR-XCT-010; every FR that stores a text written by the user

### BR-XCT-021 — Local data that can no longer be opened

- **Rule:** When the key of the local data on the device can no longer be read (invalidated or deleted by the device) or the local data does not open with it (it was protected with another key), the app keeps running: the local data is deleted, created again empty and downloaded again from the server. Changes that were still waiting to be uploaded are lost.
- **On violation:** —; the user is told that the data on this device was downloaded again and that changes not yet uploaded were lost.
- **Source:** DEC-135
- **Status:** confirmed
- **Applies to:** FR-XCT-005, FR-XCT-006

### BR-XCT-022 — Amounts always fit

- **Rule:** An amount never goes past the place it is written in. Where there is little room (the middle of a circular chart) it is written in the longest of these forms that can be read: whole, rounded to units, and from 1,000,000 on in millions with one decimal ("12.3 M"), rounded half away from zero. The whole amount is written beside it.
- **On violation:** —
- **Source:** DEC-226
- **Status:** confirmed
- **Applies to:** FR-STA-013, FR-STA-015, FR-STA-017, FR-HOM-009

### BR-XCT-023 — Cents nobody uses

- **Rule:** In the currencies whose cents are not used in daily life (COP, CLP, PYG, JPY, KRW, VND, ISK, IDR), an amount whose cents are zero is written without them: "1.500.000 COP". When it has cents, as interest can leave them, they are always written. Every amount is still stored and calculated with two decimals (BR-CUR-001).
- **On violation:** —
- **Source:** DEC-259
- **Status:** confirmed; the list of currencies is `assumed`
- **Applies to:** FR-SET-004, FR-HOM-002

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L446; DEC-029 | Very fluid animations comparable to Duolingo, including an opening animation and animations when creating items; the app must not feel rigid. | UX (mandatory) |
| SRC L20, L64, L176 | Long lists load progressively (lazy loading). | performance |
| SRC L450 | Search results appear while typing. | performance |
| SRC L448 | Switching language must not crash the app. | reliability |
| SRC L444 | Every input is validated. | security |
| DEC-014 | Every core operation works offline and syncs later without data loss. | offline, reliability |
| DEC-029 | Android only for now. | compatibility |
| DEC-087 | Messages never show identifiers or technical data; a change saved on the device is reported at once, whatever the server's state. | usability, reliability |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-SET-003 | Settings | Number format options. |
| BR-AUT-008 | Authentication | Usernames in sharing. |
| FR-NOT-003 | Notifications | Upload failure notifications. |
