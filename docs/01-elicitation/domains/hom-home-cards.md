# HOM — Home & dashboard cards

> Requirements catalog for the home and dashboard cards domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

What the home offers: its two sections, the fixed and movable dashboard cards, the card catalog, card
settings, ordering and sharing. The data each dashboard card shows is owned by its domain (ACC, TRX, PLN, STA,
BUD, GOL); the image rendering is in XCT.

## Functional requirements

### FR-HOM-001 — Home sections

- **Statement:** The home offers two sections: a main section with dashboard cards, and a budgets-and-goals section that shows the user's budgets and goals, or a welcome message for each kind when there are none.
- **Source:** SRC L5, L132-136
- **Status:** confirmed
- **Screen notes:** UI-HOM-001, UI-HOM-006
- **Depends on:** FR-BUD-002, FR-GOL-002

### FR-HOM-002 — Fixed dashboard cards

- **Statement:** The home always starts with the net worth card, followed by the accounts card, the gauges card and the latest transactions card. These four cards cannot be removed or moved (DEC-168, DEC-185, DEC-243).
- **Source:** SRC L123; DEC-039, DEC-243
- **Status:** confirmed
- **Screen notes:** UI-HOM-002, UI-HOM-011

### FR-HOM-003 — Default movable cards

- **Statement:** A new user's home shows, after the fixed cards, the spending breakdown, latest transactions and upcoming planned payments cards, in that order.
- **Source:** SRC L10
- **Status:** confirmed
- **Screen notes:** UI-HOM-002

### FR-HOM-004 — Add dashboard cards to the home

- **Statement:** The user can add to the home any card of the catalog that is not already on it: the default movable cards and every statistics card. The system confirms the addition, and from then on the card offers removal from the home instead of addition.
- **Source:** SRC L195, L227
- **Status:** confirmed
- **Rules:** BR-HOM-004, BR-HOM-005
- **Screen notes:** UI-HOM-002
- **Depends on:** FR-STA-001

### FR-HOM-005 — Remove a movable card

- **Statement:** The user can remove any movable card from the home, after confirming.
- **Source:** SRC L62, L90, L93
- **Status:** confirmed
- **Rules:** BR-XCT-010
- **Screen notes:** UI-HOM-004

### FR-HOM-006 — Reorder movable cards

- **Statement:** The user can change the order of the movable cards; the order is kept for the next visits.
- **Source:** SRC L121
- **Status:** confirmed
- **Rules:** BR-HOM-006
- **Screen notes:** UI-HOM-005

### FR-HOM-007 — Accounts card content

- **Statement:** The accounts card shows the selected accounts (up to 3), each with type, name, currency, balance, how much of it is in its pockets and color, and gives access to creating an account and to each account's detail.
- **Source:** SRC L13-14, L18, L22; DEC-321
- **Status:** confirmed
- **Rules:** BR-HOM-001, BR-ACC-032
- **Screen notes:** UI-HOM-003
- **Depends on:** FR-ACC-001, FR-ACC-008

### FR-HOM-008 — Choose the accounts shown on the accounts card

- **Statement:** The user can choose which accounts the accounts card shows, from the full list of accounts, which can be searched.
- **Source:** SRC L13
- **Status:** confirmed
- **Rules:** BR-HOM-001, BR-HOM-006
- **Screen notes:** UI-ACC-004
- **Depends on:** FR-ACC-007

### FR-HOM-009 — Spending breakdown card

- **Statement:** The spending breakdown card shows the expenses of the chosen period by category, in local currency, and gives access to the spending statistics.
- **Source:** SRC L86-90
- **Status:** confirmed
- **Rules:** BR-HOM-002, BR-STA-001, BR-STA-002, BR-STA-003
- **Depends on:** FR-STA-013

### FR-HOM-010 — Latest transactions card

- **Statement:** The latest transactions card shows the most recent transactions and gives access to the full transaction history.
- **Source:** SRC L63
- **Status:** confirmed
- **Rules:** BR-HOM-003
- **Depends on:** FR-TRX-013

### FR-HOM-011 — Upcoming planned payments card

- **Statement:** The upcoming planned payments card shows the planned payment occurrences due within the chosen period and gives access to the full list of planned payments.
- **Source:** SRC L92-93
- **Status:** confirmed
- **Rules:** BR-HOM-002, BR-STA-019, BR-PLN-020
- **Depends on:** FR-PLN-002

### FR-HOM-012 — Card period

- **Statement:** The user can set the period of the spending breakdown and upcoming planned payments cards; the setting is kept per card. Cancelling leaves the previous period.
- **Source:** SRC L90, L93
- **Status:** confirmed
- **Rules:** BR-HOM-002, BR-HOM-006
- **Screen notes:** UI-HOM-004

### FR-HOM-013 — Share a dashboard card

- **Statement:** The user can share a dashboard card as an image of the card with its items.
- **Source:** SRC L1, L62
- **Status:** confirmed
- **Rules:** BR-XCT-011
- **Screen notes:** UI-HOM-004
- **Depends on:** FR-XCT-004

### FR-HOM-014 — Gauges card

- **Statement:** The gauges card shows one gauge each for balance, cash flow, outlook, expenses, credit, receivables and payables. Selecting a gauge leads to the matching statistics section.
- **Source:** SRC L123; DEC-012, DEC-032
- **Status:** confirmed
- **Rules:** BR-STA-014
- **Screen notes:** UI-HOM-007
- **Depends on:** FR-STA-022

### FR-HOM-015 — Widgets

- **Statement:** The user can place widgets on the home screen of their phone that show the available money with the income and expenses of the current month; the income and expenses of the week, the month or the year; a budget; a goal; or the planned payments due in the next 30 days; and that start recording an expense, an income or a transfer.
- **Source:** DEC-239, DEC-246
- **Status:** confirmed
- **Rules:** BR-HOM-007
- **Screen notes:** UI-HOM-009

### FR-HOM-016 — First steps

- **Statement:** The system shall guide a new user through four first steps on the home: adding an account, recording a transaction, planning a payment and creating a budget. Each is marked as done once the user has one; the guide ends when all four are done or the user hides it on that device.
- **Source:** DEC-240
- **Status:** confirmed
- **Screen notes:** UI-HOM-010

## Business rules

### BR-HOM-001 — Accounts on the accounts card

- **Rule:** The accounts card shows between 1 and 3 accounts when the user has at least one account, and none otherwise. A user who has never chosen sees the most recently created accounts, up to 3. Deleting a shown account removes it from the selection.
- **On violation:** Selecting a fourth account is refused; removing the last one while other accounts exist is refused.
- **Source:** SRC L13-14
- **Status:** assumed
- **Assumption:** The 1–3 range is from the source; the default selection and the behavior after deletion are team proposals.
- **Applies to:** FR-HOM-007, FR-HOM-008

### BR-HOM-002 — Card period options

- **Rule:** Card periods are: today, this week, this month, last month, this year, 7 days, 30 days, 12 weeks, 6 months, 1 year and 5 years. Calendar periods follow BR-TRX-020 and the month start day; last month is the whole month before the current one. The upcoming planned payments card, which looks forward, does not offer last month. The default is "this month".
- **On violation:** —
- **Source:** SRC L90, L93; DEC-233 (last month)
- **Status:** assumed
- **Assumption:** The options are listed for the spending breakdown card (SRC L90) and reused for the planned payments card; the default is a team proposal.
- **Applies to:** FR-HOM-009, FR-HOM-011, FR-HOM-012

### BR-HOM-003 — Number of latest transactions

- **Rule:** The latest transactions card shows the 5 most recent non-deleted transactions, newest first.
- **On violation:** —
- **Source:** SRC L63
- **Status:** confirmed
- **Applies to:** FR-HOM-010

### BR-HOM-004 — A dashboard card appears once

- **Rule:** Each dashboard card of the catalog can be on the home at most once.
- **On violation:** A card already on the home is offered for removal, not addition.
- **Source:** SRC L227
- **Status:** assumed
- **Assumption:** Implied by the add/remove toggle in the source.
- **Applies to:** FR-HOM-004

### BR-HOM-005 — Statistics cards are added from the home

- **Rule:** Statistics cards can be added to the home only through the home's add-cards function, not from the statistics area.
- **On violation:** —
- **Source:** SRC L195
- **Status:** confirmed
- **Applies to:** FR-HOM-004

### BR-HOM-006 — Home layout is stored per user

- **Rule:** Card order, card periods and the accounts selected for the accounts card are stored in the user profile and are the same on every device.
- **On violation:** —
- **Source:** SRC L121; DEC-045
- **Status:** assumed
- **Assumption:** The source requires the order to be kept; storing it in the profile follows the multi-device decision.
- **Applies to:** FR-HOM-006, FR-HOM-008, FR-HOM-012

### BR-HOM-007 — What a widget may show

- **Rule:** A widget shows no figure while amounts are hidden (BR-SET-002), while the app lock is on (BR-SET-005), while the user covers them from a widget, or without a signed-in user. With the app lock on, the names of budgets, goals and payments are not shown either. A widget never uncovers what the app hides. Recording from a widget waits until the app is unlocked and the user signed in, and follows the same validations and confirmation as inside the app.
- **On violation:** —
- **Source:** DEC-239
- **Status:** confirmed
- **Applies to:** FR-HOM-015

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L121 | Reordering dashboard cards is smooth and immediate. | UX |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-STA-014 | Statistics | Gauge formulas. |
| FR-XCT-004 | Cross-cutting | Image rendering and sharing. |
| BR-XCT-011 | Cross-cutting | Shared images hide amounts when hide amounts is on. |
| BR-TRX-020 | Transactions | Calendar period boundaries. |
