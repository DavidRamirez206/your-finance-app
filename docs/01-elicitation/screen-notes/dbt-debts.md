# DBT — Debts: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-DBT-001 — Debts screen

- **Where:** Debts.
- **Detail:** A top container swiped left or right between "Active" and "Closed". Active shows the latest 10 debts with a magnifying glass for search and a "view all" option with filters; each debt card has an "Add record" option opening the form: debt action (Repay debt / Increase debt), account, amount (calculator). A floating button offers "I lent" and "I borrowed"; "I borrowed" shows a screen titled "I borrowed from someone" with the choice of a person or "bank loans, credit card". Each card is offered with its available credit, and a user without cards creates one there (DEC-230). Above the active debts, unless only the ones owed to the user are looked at, what is owed on each credit card, each opening its account (DEC-230). In a debt, its records and the changes of its due date go newest first, five at a time, and can be turned around. The due date says "No due date" until one is chosen. "It has monthly interest" opens the rate and, under it, what each month costs, with "See the next six months". The detail offers "Forgive the debt" and "Record this month's interest" (DEC-260). In the forms of a debt and of a bank loan, "It already existed" says that no balance changes and hides the note; its detail says so too and offers "Delete the debt" (DEC-270). The form of a bank loan has an optional "Monthly insurance", and paying an installment shows it beside the principal and the interest (DEC-272).
- **Source:** SRC L186-192; DEC-230, DEC-260, DEC-270
- **Related:** FR-DBT-001, FR-DBT-002, FR-DBT-003, FR-DBT-004, FR-DBT-005, FR-DBT-006

### UI-DBT-002 — Net with a person

- **Where:** Debts, above the active ones, while all kinds are looked at.
- **Detail:** A container for each person and currency with debts on both sides: what they owe the user, what the user owes them and the net. A button opens a form with the two ways to settle, what each one does, and the account.
- **Source:** DEC-255
- **Related:** FR-DBT-016

### UI-DBT-003 — Totals of the debts

- **Where:** Debts, first thing in "Active", unless something is being searched.
- **Detail:** Two containers side by side, with the colors the debts already have: what the user owes and what they are owed, each with its total. One goes under the other when a figure does not fit whole. Below, how much of what is owed is on cards, loans and mortgages, when there is some, and the currencies left out.
- **Source:** DEC-325
- **Related:** FR-DBT-021, BR-DBT-022

### UI-DBT-004 — Reminders of a debt

- **Where:** New debt, once it has a due date, new bank loan, and a debt that is active.
- **Detail:** The same choices as in a planned payment: the reminders, their time and when the next one comes. In a debt, a line says how it is reminded and opens them, with a button to save that asks to confirm. In a bank loan they say that they are of each installment and when the next one is due, and its planned payment shows them too. Without permission to notify they are shown but cannot be used, with the reason (UI-NOT-006).
- **Source:** DEC-331
- **Related:** FR-DBT-022, BR-DBT-023
