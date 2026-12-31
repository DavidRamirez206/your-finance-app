# PLN — Planned payments & recurrence: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-PLN-001 — Planned payment form and recurrence dialog

- **Where:** New planned payment.
- **Detail:** Divided into containers; the first is a horizontal selector with rounded corners: Income, Expense, Transfer (DEC-262); a transfer asks for the source and the destination account instead of the category, the payment method and the person. The payment method follows the account as in a new transaction, with its debit cards and the choice between an account and a credit card (DEC-235, DEC-280). The recurrence opens in a pop-up. Daily: "Every _ day(s)". Weekly: "Every _ week" (singular for 1, plural for 2 or more) and circles SUN, MON, TUE, WED, THU, FRI, SAT that can be selected or deselected. Monthly: "Every _ month(s)" and a checkbox choice between "Every day _" (with the warning about months without that day) and "Every first/second/third/fourth <weekday> of the month". Yearly: "Every _ year(s)". End: forever, until a date (calendar), number of events.
- **Source:** SRC L229-257; DEC-235
- **Related:** FR-PLN-001, FR-PLN-007, BR-PLN-004, BR-PLN-005

### UI-PLN-002 — Confirming a date

- **Where:** "Confirm" on a pending date of a planned payment.
- **Detail:** A panel from the bottom with the planned amount, which can be changed in the currency it was planned in, and, from an account in another currency, what is recorded there with the rate. Below, the account it is charged to, which can be changed (DEC-261), with its balance, in red when it is not enough, and how it is paid when the other account offers several ways; for a transfer, the destination and what arrives in its currency. For an installment: the total, its principal and its interest, which cannot be changed, and the account that pays, already chosen when one has enough; with its balance, what leaves it in its currency, and in red when it is not enough. Without an account that can pay, it says that one is needed. For one of a credit card, "Pay the whole card" opens the sheet of UI-ACC-013 instead (DEC-308). The question that follows leaves the panel behind it: declining it loses nothing.
- **Source:** DEC-021, DEC-046, DEC-227, DEC-308
- **Related:** FR-PLN-005, FR-ACC-042, BR-ACC-016, BR-PLN-010

### UI-PLN-003 — Paying ahead

- **Where:** "Pay ahead" on an installment plan with pending installments.
- **Detail:** A panel from the bottom with what is owed in installments, the amount, a shortcut for everything owed, and two cards, "Finish sooner" (chosen) and "Pay less each month", each with the installments left, the next one and the interest saved, updated while typing. Then the account that pays, already proposed, its balance, and what leaves it in its currency. An amount above what is pending is said in red at once. The question that follows warns that the bank may use other dates or charges, and leaves the panel behind it. With an overdue installment, the message says to pay it first.
- **Source:** DEC-241
- **Related:** FR-ACC-024, BR-ACC-029

### UI-PLN-004 — The time of the reminders

- **Where:** The planned payment form, under the days of the reminders.
- **Detail:** The time, with "general time" beside it while the payment has none of its own. Choosing it opens the clock, with "Use the general one" when it has its own. Below, when the next one comes, as an alarm says it ("Next reminder: tomorrow · 9:00"), in red when none is left to come, and with the way to the settings when the reminders of planned payments are off.
- **Source:** DEC-311, DEC-314
- **Related:** FR-PLN-006, BR-PLN-006
