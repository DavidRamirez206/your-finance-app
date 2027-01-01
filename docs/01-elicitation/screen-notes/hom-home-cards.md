# HOM — Home & dashboard cards: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-HOM-001 — Two horizontally swiped sections

- **Where:** Home.
- **Detail:** The home has two sections, main and budgets-and-goals; the user swipes left or right to move between them. Each section has its own cards.
- **Source:** SRC L3-7, L132
- **Related:** FR-HOM-001

### UI-HOM-002 — Card stack

- **Where:** Home, main section.
- **Detail:** Cards are stacked one below another: net worth, accounts, gauges, latest transactions, then the movable cards; a fixed "Add more cards" option is always last.
- **Source:** SRC L9-10, L123
- **Related:** FR-HOM-002, FR-HOM-003, FR-HOM-004

### UI-HOM-003 — Accounts card chips

- **Where:** Accounts card.
- **Detail:** Title "Accounts" with a right-pointing arrow that opens the account selection. Up to four chips: up to three accounts plus an "Add account" chip with a "+" and transparent background. An account chip shows the account type's logo, the name beside it, and below them the currency and balance and, when there is some, what is in its pockets (DEC-321), on the account's color. Layout: one account → account on the left, "Add account" on the right; two accounts → side by side with "Add account" centered below; three accounts → 2×2 grid with "Add account" at position (2,2). Tapping an account chip opens its detail.
- **Source:** SRC L13-18
- **Related:** FR-HOM-007, FR-HOM-008, BR-HOM-001

### UI-HOM-004 — Card menu and "Show more"

- **Where:** Movable cards.
- **Detail:** Three dots in the top right corner open a pop-up. Latest transactions: remove card, share. Spending breakdown: "Card settings" with period options and buttons Cancel, Remove card, Save. Upcoming planned payments: period, remove card, cancel, save. A "Show more" option at the bottom left leads to the full list or statistics. The planned payments list has a search and a floating "+" at the bottom right.
- **Source:** SRC L62-63, L90, L93
- **Related:** FR-HOM-005, FR-HOM-012, FR-HOM-013

### UI-HOM-005 — Drag to reorder

- **Where:** Movable cards.
- **Detail:** Pressing and holding a card lets the user drag it above or below another card.
- **Source:** SRC L121
- **Related:** FR-HOM-006

### UI-HOM-006 — Budgets and goals section

- **Where:** Home, second section.
- **Detail:** Two blocks, budgets and goals, each with its own welcome message when empty.
- **Source:** SRC L132-136
- **Related:** FR-HOM-001, FR-BUD-002, FR-GOL-002

### UI-HOM-007 — Gauges

- **Where:** Gauges card.
- **Detail:** Each gauge looks like a car speedometer with yellow, orange and green zones. Tapping a gauge opens its statistics section.
- **Source:** SRC L123
- **Related:** FR-HOM-014, BR-STA-014
- **Open points:** How the three bands map to the three colors once formulas are validated (Q-STA-002).

### UI-HOM-008 — Create-transaction floating button

- **Where:** Home and transaction history.
- **Detail:** A floating button opens the new transaction screen.
- **Source:** SRC L95
- **Related:** FR-TRX-001, FR-TRX-002, FR-TRX-003

### UI-HOM-009 — Widgets

- **Where:** Home screen of the phone; Settings, section "On your phone's home screen".
- **Detail:** "My money", 4 × 2: an eye that covers the figures, available money in large, a bar with how much of the income was spent, income and expenses of the month side by side, and three buttons with their icon and color: expense, income, transfer. "Record", 4 × 1: only the three buttons. "Cash flow", 4 × 2: arrows between week, month and year, and a bar for each side. "Budgets", 4 × 2: arrows, what is left in large, bar and percentage. "Goals", 2 × 2: ring with the icon and percentage, name and arrows. "Upcoming payments", 4 × 3: as many rows as fit, with icon, name, day and amount, and an option to plan another. All can be resized, use the colors of the theme in use and open their screen when touched outside a button. In Settings, a row that moves sideways shows each one drawn with the user's figures; choosing it asks the phone to add it, and where the phone cannot, a text explains how to do it by hand.
- **Source:** DEC-239, DEC-246
- **Related:** FR-HOM-015

### UI-HOM-010 — First steps

- **Where:** Home, above the net worth card.
- **Detail:** A card with the four steps, each with its reason in one line; the ones done carry a check and lose the reason. A step opens its form; before there is an account, all of them open the account form. A cross hides the card, and a link opens the lessons.
- **Source:** DEC-240
- **Related:** FR-HOM-016

### UI-HOM-011 — Net worth card

- **Where:** Home, first card.
- **Detail:** The net worth in large, with its explanation under it. Below a line, the title "Available money" with a small "i" beside it, and its value under the title. The "i" opens and closes how it is computed, under the value (DEC-324).
- **Source:** DEC-168, DEC-324
- **Related:** FR-HOM-002, BR-STA-014
