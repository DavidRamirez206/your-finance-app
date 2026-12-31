# HOM — Home & dashboard cards: specification

> Detailed specification of the home and dashboard cards domain.
> Requirements: `../01-elicitation/domains/hom-home-cards.md`.

## 1. Overview

The home has two sections. The main section starts with four fixed dashboard cards (net worth, accounts,
gauges and latest transactions) followed by movable cards the user adds, removes, orders and configures; the second section
shows budgets and goals. The layout is stored in the user profile and is the same on every device.

Depends on: STA (gauges and statistics cards), ACC, TRX, PLN, BUD, GOL, XCT (sharing).

## 2. Entities

### Home layout

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| owner | User | reference | yes | one layout per user | — | system |
| cards | Ordered movable cards | list | yes | each catalog card at most once (BR-HOM-004) | spending breakdown, latest transactions, upcoming planned payments | user |
| shownAccounts | Accounts on the accounts card | references | yes | 1–3 when accounts exist (BR-HOM-001) | up to 3 most recently created | user |

### Dashboard card (movable)

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| kind | Catalog entry | enum | yes | spending breakdown, latest transactions, upcoming planned payments, or a statistics card | — | user |
| position | Order among movable cards | integer | yes | unique | appended | user |
| period | Period (cards that have one) | enum | if applicable | BR-HOM-002 | this month | user |

## 3. States

A catalog card is either on the home or not; adding and removing toggle it.

## 4. Domain invariants

- Gauges card first, accounts card second, always present (FR-HOM-002).
- BR-HOM-004 — No catalog card twice.
- BR-HOM-006 — Layout stored in the profile.

## 5. Events and notifications

None.

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-HOM-001 — Home sections

**Description:** Main section with dashboard cards; budgets-and-goals section.

**Actor:** user · **Trigger:** opening the app

**Preconditions**
- Signed in.

**Main flow**
1. The system shows the main section.
2. The user moves to the second section, which shows budgets (FR-BUD-002) and goals (FR-GOL-002), each with its welcome message when empty.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-HOM-001-01 — One section (DEC-168)**
  Given a signed-in user with one budget and no goals
  When they open the home
  Then the home has one section with its fixed cards, and the budgets and the goals are reached from the side menu

**Edge cases**
- None.

**Traceability:** FR-HOM-001 · SRC L5, L132-136

### FR-HOM-002 — Fixed dashboard cards

**Description:** Net worth, accounts, gauges and latest transactions, in this order; none can be removed or moved.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system shows the net worth card, the accounts card, the gauges card and the latest transactions card, then the movable cards in order, then the add-cards option.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-HOM-002-01 — Order (DEC-168, DEC-243)**
  Given any user
  When the home is shown
  Then the net worth card is first, the accounts card second and the gauges card third
- **AC-HOM-002-02 — Not removable**
  Given the gauges card
  When the user looks at its actions
  Then there is no remove or move action
- **AC-HOM-002-03 — Net worth and available money (DEC-168, BR-STA-015)**
  Given data set S1
  When the home is shown
  Then the net worth card shows 2,600,000.00 and, below, the available money of cash, checking, savings and general accounts
- **AC-HOM-002-04 — General accounts and pockets (BR-STA-014, BR-ACC-032, DEC-310)**
  Given a general account with 200,000.00, a savings account with 100,000.00, of which 40,000.00 are in a pocket, and an investment account with 650,000.00
  When the home is shown
  Then the available money is 260,000.00
  And, when the user asks how it is computed, the system says which accounts it adds, that what is in pockets is taken off, and that neither what the credit cards let them spend nor the accounts excluded from statistics count (DEC-324)

**Edge cases**
- None.

**Traceability:** FR-HOM-002 · DEC-039, DEC-168, DEC-310 · SRC L123

### FR-HOM-003 — Default movable cards

**Description:** New users get three movable cards.

**Actor:** system · **Trigger:** registration

**Preconditions**
- None.

**Main flow**
1. The system creates the layout with spending breakdown, latest transactions and upcoming planned payments, in that order.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-HOM-003-01 — Defaults**
  Given a newly registered user
  When the home is shown
  Then after the fixed cards come spending breakdown, latest transactions and upcoming planned payments

**Edge cases**
- None.

**Traceability:** FR-HOM-003 · SRC L10

### FR-HOM-004 — Add dashboard cards to the home

**Description:** Any catalog card not on the home can be added from the home.

**Actor:** user · **Trigger:** the add-cards option

**Preconditions**
- None.

**Main flow**
1. The system lists the catalog: the three default movable cards and every statistics card, each marked as on the home or not (BR-HOM-004).
2. The user adds one; the system confirms the addition and appends it; its action becomes "remove from home".

**Alternative and error flows**
- **A1 — Already on the home** (BR-HOM-004): only removal is offered.

**Postconditions**
- The card is last among movable cards.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| card | enum | yes | catalog card not on the home | — | BR-HOM-004, BR-HOM-005 |

**Acceptance criteria**

- **AC-HOM-004-01 — Add a statistics card (BR-HOM-005)**
  Given the credit utilization card not on the home
  When the user adds it from the home's add-cards option
  Then it appears last on the home and its action becomes "remove from home"
- **AC-HOM-004-02 — No duplicates (BR-HOM-004)**
  Given the credit utilization card on the home
  When the user opens the catalog
  Then that card offers only removal

**Edge cases**
- A removed default card can be added back.

**Traceability:** FR-HOM-004 · BR-HOM-004, BR-HOM-005 · SRC L195, L227

### FR-HOM-005 — Remove a movable card

**Description:** Movable cards can be removed after confirming.

**Actor:** user · **Trigger:** removing a card

**Preconditions**
- The card is movable.

**Main flow**
1. The system asks to confirm (BR-XCT-010); the card is removed from the layout.

**Alternative and error flows**
- None.

**Postconditions**
- The card returns to the catalog as "add to home".

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| card | reference | yes | movable | — | BR-XCT-010 |

**Acceptance criteria**

- **AC-HOM-005-01 — Remove (BR-XCT-010)**
  Given the latest transactions card on the home
  When the user removes it and confirms
  Then it is no longer on the home
- **AC-HOM-005-02 — Declined (BR-XCT-010)**
  Given the same card
  When the user declines the confirmation
  Then it stays

**Edge cases**
- Removing all movable cards leaves only the fixed cards and the add option.

**Traceability:** FR-HOM-005 · BR-XCT-010 · SRC L62, L90, L93

### FR-HOM-006 — Reorder movable cards

**Description:** Movable cards can be reordered; the order is stored.

**Actor:** user · **Trigger:** moving a card

**Preconditions**
- At least two movable cards.

**Main flow**
1. The user moves a card above or below another; the system stores the new order in the profile (BR-HOM-006).

**Alternative and error flows**
- None.

**Postconditions**
- Every device shows the new order.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| order | list | yes | movable cards only | — | BR-HOM-006 |

**Acceptance criteria**

- **AC-HOM-006-01 — Stored order (BR-HOM-006)**
  Given cards A, B, C
  When the user moves C above A
  Then the order is C, A, B, and it is the same after restarting the app and on another device

**Edge cases**
- Fixed cards cannot be targets above the latest transactions card.

**Traceability:** FR-HOM-006 · BR-HOM-006 · SRC L121

### FR-HOM-007 — Accounts card content

**Description:** Up to 3 selected accounts plus access to create an account.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system shows each selected account (BR-HOM-001) with type, name, currency, balance, what its pockets hold when there is something, and color, and the create-account entry.
2. Selecting an account opens its detail (FR-ACC-008).

**Alternative and error flows**
- **A1 — No accounts** (BR-HOM-001): only the create-account entry.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-HOM-001 |

**Acceptance criteria**

- **AC-HOM-007-01 — Default selection (BR-HOM-001)**
  Given accounts created in this order: A, B, C, D, and no selection made
  When the home is shown
  Then the accounts card shows D, C and B
- **AC-HOM-007-02 — No accounts (BR-HOM-001)**
  Given a new user
  When the home is shown
  Then the accounts card only offers to create an account
- **AC-HOM-007-03 — What is in pockets (BR-ACC-032)**
  Given "Savings" with 500,000.00, of which 200,000.00 are in its pockets
  When the home is shown
  Then the accounts card says 500,000.00 and that 200,000.00 are in pockets, and the available money is 300,000.00

**Edge cases**
- Hide amounts masks balances here too.

**Traceability:** FR-HOM-007 · BR-HOM-001, BR-ACC-032 · DEC-321 · SRC L13-14, L18, L22

### FR-HOM-008 — Choose the accounts shown on the accounts card

**Description:** 1 to 3 accounts chosen from a searchable list.

**Actor:** user · **Trigger:** opening the account selection

**Preconditions**
- At least one account.

**Main flow**
1. The system lists all accounts (FR-ACC-007) with the current selection marked.
2. The user selects or deselects within 1–3 (BR-HOM-001); the selection is stored (BR-HOM-006).

**Alternative and error flows**
- **A1 — Fourth account** (BR-HOM-001): refused.
- **A2 — Removing the last one** (BR-HOM-001): refused.

**Postconditions**
- The card shows the selection, on every device.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| shownAccounts | references | yes | 1–3 | most recent up to 3 | BR-HOM-001, BR-HOM-006 |

**Acceptance criteria**

- **AC-HOM-008-01 — Fourth refused (BR-HOM-001)**
  Given A, B and C selected
  When the user selects D
  Then it is refused until one is deselected
- **AC-HOM-008-02 — Last cannot be removed (BR-HOM-001)**
  Given only A selected and other accounts exist
  When the user deselects A
  Then it is refused
- **AC-HOM-008-03 — Stored (BR-HOM-006)**
  Given the selection changed to A and C
  When the user opens the app on another device
  Then the accounts card shows A and C
- **AC-HOM-008-04 — Deleted account (BR-HOM-001)**
  Given A and C selected
  When C is deleted
  Then the card shows only A

**Edge cases**
- None.

**Traceability:** FR-HOM-008 · BR-HOM-001, BR-HOM-006 · SRC L13

### FR-HOM-009 — Spending breakdown card

**Description:** Expenses by category for the card's period, in local currency.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system computes expenses of the card's period (BR-HOM-002) by top-level category with the statistics rules (BR-STA-001, BR-STA-002, BR-STA-003).
2. "Show more" opens the spending section of statistics.

**Alternative and error flows**
- **A1 — No expenses**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-HOM-002 | this month | BR-HOM-002 |

**Acceptance criteria**

- **AC-HOM-009-01 — Same as statistics (BR-STA-001, BR-STA-002, BR-STA-003)**
  Given data set S1 of the statistics specification
  When the card shows this month
  Then it shows Housing 1,500,000.00, Food & drinks 1,200,000.00, Communication, PC 100,000.00 and Financial expenses 24,000.00
- **AC-HOM-009-02 — Default period (BR-HOM-002)**
  Given a new user
  When the card is shown
  Then its period is this month

**Edge cases**
- None.

**Traceability:** FR-HOM-009 · BR-HOM-002, BR-STA-001, BR-STA-002, BR-STA-003 · SRC L86-90

### FR-HOM-010 — Latest transactions card

**Description:** The 5 most recent transactions and access to the history.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system shows the 5 most recent non-deleted transactions (BR-HOM-003).
2. "Show more" opens the history.

**Alternative and error flows**
- **A1 — Fewer than 5**: all are shown.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-HOM-003 |

**Acceptance criteria**

- **AC-HOM-010-01 — Five newest (BR-HOM-003)**
  Given 8 transactions
  When the card is shown
  Then the 5 newest are listed, newest first
- **AC-HOM-010-02 — Deleted excluded (BR-HOM-003)**
  Given the newest transaction deleted
  When the card is shown
  Then the next 5 newest are listed

**Edge cases**
- Pending offline transactions are included and marked.

**Traceability:** FR-HOM-010 · BR-HOM-003 · SRC L63

### FR-HOM-011 — Upcoming planned payments card

**Description:** Pending occurrences due within the card's period.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system lists pending occurrences due up to the end of the card's period (BR-HOM-002), by due date and each with its amount (BR-PLN-020). The overdue ones go first, marked as such (BR-STA-019).
2. "Show more" opens planned payments (FR-PLN-002).

**Alternative and error flows**
- **A1 — None**: empty state.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-HOM-002 | this month | BR-HOM-002 |

**Acceptance criteria**

- **AC-HOM-011-01 — Within period (BR-HOM-002)**
  Given today 2026-03-10, period this month, and pending occurrences due 2026-03-15 and 2026-04-01
  When the card is shown
  Then only the 2026-03-15 occurrence is listed
- **AC-HOM-011-02 — No month already over (BR-HOM-002, DEC-233)**
  Given the settings of the upcoming planned payments card
  When the user opens the period
  Then every option of BR-HOM-002 is offered but last month
- **AC-HOM-011-03 — Overdue first (BR-STA-019)**
  Given today 2026-03-10, period this month, and pending occurrences due 2026-03-02 and 2026-03-15
  When the card is shown
  Then the one of 2026-03-02 goes first, marked as overdue, until it is confirmed or skipped
- **AC-HOM-011-04 — An installment shows its own amount (BR-PLN-020)**
  Given a plan whose first installment was 124,000.00 and whose second one, of 122,000.00, is due
  When the card or the widget of upcoming payments is shown
  Then it says 122,000.00

**Edge cases**
- Rolling periods (7 days, 30 days, …) look forward from today for this card.

**Assumptions**
- Looking forward for rolling periods is a team proposal.

**Traceability:** FR-HOM-011 · BR-HOM-002, BR-STA-019, BR-PLN-020 · DEC-320 · SRC L92-93

### FR-HOM-012 — Card period

**Description:** Period per card, stored.

**Actor:** user · **Trigger:** card settings

**Preconditions**
- The card has a period.

**Main flow**
1. The user picks a period (BR-HOM-002) and saves; cancel keeps the previous one.
2. The system stores it in the profile (BR-HOM-006).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | today, this week, this month, last month, this year, 7 days, 30 days, 12 weeks, 6 months, 1 year, 5 years | this month | BR-HOM-002 |

**Acceptance criteria**

- **AC-HOM-012-01 — Options (BR-HOM-002)**
  Given the spending breakdown card settings
  When the user opens the period
  Then the eleven options of BR-HOM-002 are offered
- **AC-HOM-012-02 — Stored and cancelled (BR-HOM-006)**
  Given the card at "this month"
  When the user picks "6 months" and cancels, then picks "1 year" and saves
  Then the card shows "1 year", also on another device
- **AC-HOM-012-03 — Last month (BR-HOM-002, DEC-233)**
  Given today 2026-04-01 and the month start day 1
  When the user picks "last month"
  Then the card covers 2026-03-01 to 2026-03-31; with the month start day 15 and today 2026-03-31, 2026-02-15 to 2026-03-14

**Edge cases**
- None.

**Traceability:** FR-HOM-012 · BR-HOM-002, BR-HOM-006 · SRC L90, L93

### FR-HOM-013 — Share a dashboard card

**Description:** A dashboard card can be shared as an image.

**Actor:** user · **Trigger:** sharing

**Preconditions**
- None.

**Main flow**
1. The system renders the card as an image following BR-XCT-011 and hands it to the device's sharing options.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| card | reference | yes | — | — | BR-XCT-011 |

**Acceptance criteria**

- **AC-HOM-013-01 — Latest transactions image (BR-XCT-011)**
  Given hide amounts off
  When the user shares the latest transactions card
  Then the image lists its 5 transactions with amounts

**Edge cases**
- None.

**Traceability:** FR-HOM-013 · BR-XCT-011 · SRC L1, L62

### FR-HOM-014 — Gauges card

**Description:** Seven gauges; each leads to its statistics section.

**Actor:** system · **Trigger:** showing the home

**Preconditions**
- None.

**Main flow**
1. The system shows the seven gauges with their bands (BR-STA-014).
2. Selecting one opens its section: balance → balance, cash flow → cash flow, outlook → outlook, expenses → spending, credit → credit, receivables and payables → assets.

**Alternative and error flows**
- **A1 — Not available**: the gauge says so.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-014 |

**Acceptance criteria**

- **AC-HOM-014-01 — Bands shown (BR-STA-014)**
  Given data set S1 of the statistics specification
  When the gauges card is shown
  Then balance, cash flow, credit and payables are good, expenses medium and receivables low
- **AC-HOM-014-02 — Navigation (BR-STA-014)**
  Given the gauges card
  When the user selects the expenses gauge
  Then the spending section opens

**Edge cases**
- None.

**Assumptions**
- The gauge-to-section mapping for receivables and payables is a team proposal.

**Traceability:** FR-HOM-014 · BR-STA-014 · DEC-012, DEC-032, DEC-053 · SRC L123

### FR-HOM-015 — Widgets

**Description:** The user's money at a glance, and a short way to record, on the home screen of the phone.

**Actor:** user · **Trigger:** placing a widget; using it

**Preconditions**
- None.

**Main flow**
1. The user places a widget, from the app or from the phone.
2. The system shows the available money and the income and expenses of the current month in local currency (BR-HOM-007).
3. The user chooses to record an expense, an income or a transfer; the app opens on a new transaction of that type (FR-TRX-001, FR-TRX-002, FR-TRX-003).

**Alternative and error flows**
- **A1 — Locked app or no session**: the new transaction appears after unlocking or signing in.
- **A2 — Something was being typed in the app**: it stays under the new transaction.

**Postconditions**
- The widgets show the latest figures when the user leaves the app.

**Acceptance criteria**

- **AC-HOM-015-01 — Figures**
  Given available money of 700,000.00 after an income of 500,000.00 and an expense of 800,000.00 in the month
  When the widget is shown
  Then it shows the three figures with the number format, the language and the theme of the app
- **AC-HOM-015-02 — Private figures (BR-HOM-007)**
  Given hidden amounts, or the app lock on
  When the widget is shown
  Then no figure can be read
- **AC-HOM-015-03 — No session**
  Given no signed-in user
  When the widget is shown
  Then it asks to sign in, without figures nor ways to record
- **AC-HOM-015-04 — Record**
  Given a widget
  When the user chooses expense, income or transfer
  Then the app opens once on a new transaction of that type, also after unlocking; turning the phone or coming back to the app later does not open it again
- **AC-HOM-015-05 — Place it from the app**
  Given the settings
  When the user chooses a widget
  Then the phone is asked to place it; a phone that does not allow it shows how to do it by hand
- **AC-HOM-015-06 — Cover the figures (BR-HOM-007)**
  Given a widget with figures
  When the user covers them on it
  Then no widget shows figures until they are shown again, and the app shows its amounts as before; while the app hides them, a widget does not offer to show them
- **AC-HOM-015-07 — Income and expenses of a period**
  Given income of 500,000.00 and expenses of 800,000.00 this month
  When the widget is shown
  Then it says that 300,000.00 more was spent than came in; moving forward shows this year, and then this week, only on that widget
- **AC-HOM-015-08 — A budget (BR-BUD-003)**
  Given budgets "Food" of 1,000,000.00 and "Small" of 500,000.00, both with 800,000.00 spent
  When the widget is shown
  Then it shows "Small", over by 300,000.00, and moving forward "Food", with 200,000.00 left; without budgets it says so
- **AC-HOM-015-09 — A goal (BR-GOL-003)**
  Given a goal "Trip" of 1,000,000.00 with 400,000.00 saved
  When the widget is shown
  Then it shows "Trip" at 40 %; without goals it says so
- **AC-HOM-015-10 — Upcoming payments**
  Given payments due today, tomorrow, in 10 days and in 3 months
  When the widget is shown
  Then it lists the first three, overdue ones first, as many as fit; choosing one opens it
- **AC-HOM-015-11 — Size**
  Given the widget of the available money
  When it is made smaller
  Then it leaves out first the bar, then the month, then the ways to record; never the available money

**Edge cases**
- An unknown type of transaction opens the app and nothing else.

**Traceability:** FR-HOM-015 · BR-HOM-007, BR-SET-002, BR-SET-005 · DEC-239, DEC-246

### FR-HOM-016 — First steps

**Description:** A short guide for who has just started.

**Actor:** user, system · **Trigger:** opening the home

**Preconditions**
- At least one of the four steps is not done, and the guide was not hidden on this device.

**Main flow**
1. The system shows the four steps, in order, and marks the ones done.
2. The user follows one; without an account, every step starts by adding one.

**Alternative and error flows**
- **A1 — Hidden**: the guide does not come back on that device.

**Postconditions**
- With the four steps done, the guide is no longer shown.

**Acceptance criteria**

- **AC-HOM-016-01 — Steps**
  Given a user without anything
  When they add an account, record an expense, plan a payment and create a budget
  Then each step is marked as done in turn, and after the last one there is no guide
- **AC-HOM-016-02 — Hidden**
  Given a user with steps to take
  When they hide the guide
  Then it is not shown again on that device

**Edge cases**
- None.

**Traceability:** FR-HOM-016 · DEC-240
