# BUD — Budgets: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-BUD-001 — Budget form

- **Where:** New budget.
- **Detail:** Sections: Main (name, description, period); Set your budget (amount with the same calculator pop-up as the initial balance, currency as in accounts); Define your budget (category, accounts, tags); Notifications (switches: tendency to exceed, budget exceeded).
- **Source:** SRC L138-160
- **Related:** FR-BUD-001, FR-XCT-001

### UI-BUD-002 — Order of the budget list

- **Where:** Budgets list and the budgets block of the home.
- **Detail:** Exceeded budgets first and finished one-time budgets last (FR-BUD-002); inside each group the rows are ordered by name, ignoring letter case and accents, so the list does not jump when amounts change. Whether another order (most used first, user-defined) is offered is decided with the screen design.
- **Source:** team decision of 2026-12-07; the meeting notes do not order the list (SRC L136, L262)
- **Related:** FR-BUD-002
