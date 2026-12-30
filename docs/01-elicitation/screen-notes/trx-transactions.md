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
- **Detail:** Each transaction is a small horizontal container in three parts: left, the category logo; middle, the category, below it the account, and a note; right, the amount and below it the running balance (if enabled). The items go by days: over those of each one, "Today", "Yesterday" or the date, and what its incomes less its expenses add up to in the local currency. A movement of a debt says whose it is: "Le presté a Luis" (DEC-259). Under the amount, smaller: the amount as it was typed when it was in another currency, or what arrived in a transfer between currencies, and "≈" with the value in the local currency when it is not local.
- **Source:** SRC L66; DEC-227
- **Related:** FR-TRX-013, FR-TRX-015

### UI-TRX-003 — Filter panel

- **Where:** Bottom of the transaction history.
- **Detail:** A fixed container with rounded corners. Collapsed, it scrolls horizontally between three bars: (1) segments 7D, 30D, 12W, 6M, 1Y (12S and 1A in Spanish); (2) "<" and ">" arrows around a center selector with Today, This week, This month, This year; (3) two date fields opening a calendar pop-up, separated by a dash. Dragged up, it no longer scrolls horizontally and shows two filters: by account (opens a screen with "All" and the account list with icons and search) and the other filter (single choice). Changes apply instantly without closing the panel.
- **Source:** SRC L68-84
- **Related:** FR-TRX-017, FR-TRX-018, FR-TRX-019, FR-TRX-020, FR-TRX-021, FR-TRX-022

### UI-TRX-004 — New transaction screen

- **Where:** New transaction.
- **Detail:** Divided into containers. First: a horizontal selector INCOME, EXPENSES, TRANSFER. Second: the amount, large, with "+" for income, "−" for expense or arrows in opposite directions for transfer; the number shrinks as it grows so it always fits; at its right, the currency, which can be changed (UI-CUR-001). Third: "Account" and "Category" for income and expense, or "From account" → "To account" for transfer, each opening its selection screen with search, with what the account holds or, for a credit card, its available credit; an expense chooses first between "Account" and "Credit card", and its list has only those (DEC-280); then the payment method, with the debit cards of the account, one to touch when there are several, or, when it has none, a way to register it right there (DEC-235), and the installments of a credit card with what they will be (DEC-230) and a switch "Interest" in every card purchase, on with several installments and off with one until the user changes it (DEC-264, DEC-271). The installments the card remembers come already set, and others can be kept for the card (DEC-295). Under them, how the next payment of the card and the one after it change (DEC-296). A new transfer has, under its accounts, an optional field for what the bank charges for it (DEC-269). A transfer to a credit card, loan or mortgage says that it pays what is owed and is not a new expense, and the category of loan interest, that only the interest goes there (DEC-236). One to a credit card that has installments says instead that it does not pay them, with "Pay card" under it (UI-ACC-013); paying it closes the form, and closing the sheet leaves everything as it was (DEC-308). What is optional follows in the same form (UI-TRX-005).
- **Source:** SRC L95-109; DEC-224, DEC-227, DEC-230, DEC-235, DEC-236, DEC-280, DEC-295, DEC-296, DEC-308
- **Related:** FR-TRX-001, FR-TRX-002, FR-TRX-003, FR-TRX-008, FR-TRX-011, FR-TRX-028, FR-TRX-029

### UI-TRX-005 — Calculator keypad and details

- **Where:** New transaction, below the containers of UI-TRX-004.
- **Detail:** A calculator keypad to type the amount (the native keyboard is not used). It shows while an amount is typed and leaves when anything else is touched; then a save button takes its place. Below what is required, in the same form, what is optional: when it was ("Today", "Yesterday" or another day of the last 30), note, tags, payer/payee, warranty, and the gross amount of an income. Saving a new movement leaves the form and says it was recorded with "Undo" beside it for 10 seconds (DEC-265). The side tab of the source was dropped after the users' feedback (DEC-224).
- **Source:** SRC L111-118; DEC-224, DEC-258, DEC-265
- **Related:** FR-TRX-004, FR-TRX-005, FR-TRX-006, FR-TRX-007, FR-TRX-009, FR-XCT-001

### UI-TRX-006 — Transaction details dialog

- **Where:** Tapping a transaction.
- **Detail:** A pop-up with the transaction's information and the actions "Close", "Edit" and, for one the user recorded, "Repeat" (FR-TRX-030). For a transaction that is not the latest, "Edit" allows only note, category and tags, and the pop-up says that it is because there are later transactions (DEC-256). An expense offers "Refund", or "Refund or cashback" on a credit card, and shows what came back and what was spent (UI-TRX-009). While a purchase or cash advance of a credit card has installments to pay, "See its installments" opens them (UI-ACC-010).
- **Source:** DEC-003, DEC-256, DEC-263, DEC-298
- **Related:** FR-TRX-024, FR-TRX-025, FR-TRX-026, BR-TRX-011

### UI-TRX-009 — Refund or cashback

- **Where:** Details of an expense.
- **Detail:** A sheet that asks how much came back, with "All of it", the most it can be and, for a credit card, whether it is a refund or cashback. It says to which account it returns and that it is not income. For a credit card it says, as the amount is given, how its next payments change, in the same words as for a purchase (UI-TRX-004). In the lists it reads "Refund · category" or "Cashback · category", as money in, and its details lead to the expense.
- **Source:** DEC-263, DEC-307
- **Related:** FR-TRX-031, BR-TRX-031, FR-ACC-037
