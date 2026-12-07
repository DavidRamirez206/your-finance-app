# TRX — Transactions: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-TRX-001 — History header

- **Where:** Transaction history.
- **Detail:** Back button, a magnifying glass for search, and three dots that open, in place, the options "Show balance on each transaction" and "Show planned payments".
- **Source:** SRC L64
- **Related:** FR-TRX-013, FR-TRX-014, FR-TRX-015, FR-TRX-016

### UI-TRX-002 — History item

- **Where:** Transaction history list (scrollable container).
- **Detail:** Each transaction is a small horizontal container in three parts: left, the category logo; middle, the category, below it the account, and a note; right, the amount, below it the running balance (if enabled) and below that the date.
- **Source:** SRC L66
- **Related:** FR-TRX-013, FR-TRX-015

### UI-TRX-003 — Filter panel

- **Where:** Bottom of the transaction history.
- **Detail:** A fixed container with rounded corners. Collapsed, it scrolls horizontally between three bars: (1) segments 7D, 30D, 12W, 6M, 1Y; (2) "<" and ">" arrows around a center selector with Today, This week, This month, This year; (3) two date fields opening a calendar pop-up, separated by a dash. Dragged up, it no longer scrolls horizontally and shows two filters: by account (opens a screen with "All" and the account list with icons and search) and the other filter (single choice). Changes apply instantly without closing the panel.
- **Source:** SRC L68-84
- **Related:** FR-TRX-017, FR-TRX-018, FR-TRX-019, FR-TRX-020, FR-TRX-021, FR-TRX-022

### UI-TRX-004 — New transaction screen

- **Where:** New transaction.
- **Detail:** Divided into containers. First: a horizontal selector INCOME, EXPENSES, TRANSFER. Second: the amount, large, with "+" for income, "−" for expense or arrows in opposite directions for transfer; the number shrinks as it grows so it always fits. Third: "Account" and "Category" for income and expense, or "From account" → "To account" for transfer, each opening its selection screen with search.
- **Source:** SRC L95-109
- **Related:** FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-011

### UI-TRX-005 — Calculator keypad and details tab

- **Where:** New transaction, fourth container.
- **Detail:** A calculator keypad to type the amount (the native keyboard is not used). On the right edge, centered, a small tab with a short "<" arrow opens the details: note, tags, payer/payee, payment method, warranty months.
- **Source:** SRC L111-118
- **Related:** FR-TRX-004, FR-TRX-005, FR-TRX-006, FR-TRX-007, FR-TRX-008, FR-TRX-009, FR-XCT-001

### UI-TRX-006 — Transaction details dialog

- **Where:** Tapping a transaction.
- **Detail:** A pop-up with the transaction's information and the actions "Close" and "Edit". For a transaction that is not the latest, "Edit" allows only note, category and tags.
- **Source:** DEC-003
- **Related:** FR-TRX-024, FR-TRX-025, FR-TRX-026, BR-TRX-011
