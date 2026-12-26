# PLN — Planned payments & recurrence: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-PLN-001 — Planned payment form and recurrence dialog

- **Where:** New planned payment.
- **Detail:** Divided into containers; the first is a horizontal selector with rounded corners: Income, Expenses. The payment method follows the account as in a new transaction, with its debit card (DEC-235). The recurrence opens in a pop-up. Daily: "Every _ day(s)". Weekly: "Every _ week" (singular for 1, plural for 2 or more) and circles SUN, MON, TUE, WED, THU, FRI, SAT that can be selected or deselected. Monthly: "Every _ month(s)" and a checkbox choice between "Every day _" (with the warning about months without that day) and "Every first/second/third/fourth <weekday> of the month". Yearly: "Every _ year(s)". End: forever, until a date (calendar), number of events.
- **Source:** SRC L229-257; DEC-235
- **Related:** FR-PLN-001, FR-PLN-007, BR-PLN-004, BR-PLN-005

### UI-PLN-002 — Confirming a date

- **Where:** "Confirm" on a pending date of a planned payment.
- **Detail:** A panel from the bottom with the planned amount, which can be changed in the currency it was planned in, and, from an account in another currency, what is recorded there with the rate. For an installment: the total, its principal and its interest, which cannot be changed, and the account that pays, already chosen when one has enough; with its balance, what leaves it in its currency, and in red when it is not enough. Without an account that can pay, it says that one is needed. The question that follows leaves the panel behind it: declining it loses nothing.
- **Source:** DEC-021, DEC-046, DEC-227
- **Related:** FR-PLN-005, BR-ACC-016, BR-PLN-010
