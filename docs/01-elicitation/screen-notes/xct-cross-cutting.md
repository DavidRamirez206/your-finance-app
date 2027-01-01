# XCT — Cross-cutting: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-XCT-001 — Amount calculator dialog

- **Where:** Any amount field (initial balance, budget amount, goal amounts, debts).
- **Detail:** A square pop-up with rounded corners that dims the background and cannot be closed by tapping outside. Three parts: top, a horizontal container with the number on the left (thousands separated) and a fixed delete icon on the right; middle, a 4×4 calculator grid with basic operations, equals, parentheses and decimal point; bottom, "Clear", "Cancel", "Save". It closes only with Cancel or Save, both asking for confirmation.
- **Source:** SRC L32
- **Related:** FR-XCT-001, BR-XCT-001

### UI-XCT-002 — Top toolbar

- **Where:** Almost every screen except creation and editing forms.
- **Detail:** A fixed toolbar that does not move on scroll: hamburger icon on the left opening the side menu, notifications bell on the right with a red dot when there are new notifications. On the home, the personal streak is next to the bell (UI-STK-001). Containers are separated so toolbars stay fixed.
- **Source:** SRC L174, DEC-317
- **Related:** FR-NOT-002

### UI-XCT-003 — Side menu

- **Where:** Side menu (slide bar).
- **Detail:** First, a container with the profile icon and the user's name in large type. Below, each option with its icon: Home, Accounts, Debts, Records, Statistics (expandable with Balance, Outlook, Cash flow, Spending, Credit, Reports, Assets), Planned payments, Budgets, Goals, Shopping lists, Warranties, Group sharing, Dark mode (switch), Hide amounts (switch), Settings. The feminine theme of the source is in the appearance settings (DEC-243).
- **Source:** SRC L180-185, L194-195, L229, L262-270; DEC-229
- **Related:** FR-AUT-010, FR-STA-001, FR-SET-001, FR-SET-003

### UI-XCT-004 — Animations

- **Where:** Whole app.
- **Detail:** An opening animation similar to Duolingo's; fluid animations everywhere, including when creating items. The app must not feel rigid. This is a strong client demand. When the app is opened, the figures of the home rise to their places from below, one after another from top to bottom, each out of its own line and never over the text under it, and the needles of the gauges turn from zero; only then and after signing in, not when the user comes back to the home from another screen. The icon the phone opens the app with stays until the home is whole, over the background of the mode chosen in the app, so no blank or half-made screen comes in between (DEC-322).
- **Source:** SRC L446; DEC-029, DEC-322
- **Related:** FR-XCT-002

### UI-XCT-005 — Confirmations

- **Where:** Every create, edit, delete and cancel action.
- **Detail:** Confirmation is requested with chips or a dialog asking the user to confirm the action.
- **Source:** SRC L32, L60, L114
- **Related:** FR-XCT-002, BR-XCT-010

### UI-XCT-006 — Back navigation

- **Where:** Every screen except the home.
- **Detail:** A back button returns to the previous screen.
- **Source:** SRC L64
- **Related:** FR-TRX-013

### UI-XCT-007 — Explanation icons

- **Where:** Statistics cards and most features; form items.
- **Detail:** An "i" icon opens the explanation; form items show a short description.
- **Source:** SRC L58, L206
- **Related:** FR-XCT-008, FR-STA-003

### UI-XCT-008 — Messages

- **Where:** Whole app: success messages, errors (also next to the field that is wrong), notices that the server cannot be reached.
- **Detail:** Messages enter and leave with fluid transitions, in the spirit of UI-XCT-004; never an abrupt dialog for a success. An error on a field is shown next to that field. Waiting for the server never freezes the app.
- **Source:** DEC-087; SRC L446
- **Related:** FR-XCT-011, BR-XCT-017, UI-XCT-004


### UI-XCT-009 — Typeface

- **Where:** Whole app, both themes and both languages.
- **Detail:** Texts use Plus Jakarta Sans; when it cannot be used, the system's sans-serif typeface. The typeface files are bundled in the app (no download at run time).
- **Source:** DEC-131
- **Related:** UI-XCT-008, BR-SET-010

### UI-XCT-010 — Safe inputs and texts

- **Where:** Every input and every place that shows a text written by a user (own or of other users: names, notes, chat, public profile, shared things).
- **Detail:** Inputs refuse code at once (BR-XCT-018) with the message next to the field. Texts are shown as plain text: never interpreted as HTML, Markdown links or rich text, never loaded in a web view, never used to build a link or intent. The photo picker offers only images (JPEG, PNG, WebP, HEIC) and the app reads the file's content before using it. No screen parses XML coming from a user or the network. Images shared as pictures (share as image) are drawn by the app, never from user markup. A character counter counts code points, as BR-XCT-019 does (👨‍👩‍👧 counts 5); previews and ellipses cut at whole graphemes. Profile photos are cached under a key that includes the photo's version (BR-AUT-011), so a replaced photo never shows the old one. Name inputs are one line (no line break key action inserts a break).
- **Source:** DEC-132, DEC-133
- **Related:** BR-XCT-018, BR-AUT-011, UI-XCT-008

### UI-XCT-011 — Lessons

- **Where:** Side menu, option "Learn"; link in the first steps of the home.
- **Detail:** A list of cards with an icon and a title that names the idea and says what it is, such as "Transfer: moving money is not spending it"; touching one opens its explanation, its example and the link to the matching screen, and closes the one that was open.
- **Source:** DEC-240, DEC-327
- **Related:** FR-XCT-013

### UI-XCT-012 — The same choices everywhere

- **Where:** Every form that asks for an account, a contact, a category or a tag.
- **Detail:** The list is the same in all of them: search, what each contact is under its name (person, company or bank) and the type of each account with what it can pay now. The missing one is created from the list and stays chosen in the form.
- **Source:** DEC-277
- **Applies to:** FR-CPT-002, FR-ACC-001

### UI-XCT-013 — Portrait only

- **Where:** Every screen.
- **Detail:** The app is designed to be used upright and does not turn with the device.
- **Source:** DEC-287
- **Related:** BR-SET-001
