# CUR — Currencies & exchange rates: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-CUR-001 — Currency selector

- **Where:** Beside the amount in transactions, debts and their records, and planned payments. Accounts, budgets and goals choose it in a field of its own, because there it is the currency they are kept in, not only the one of an amount.
- **Detail:** A pill with the currency's code at the right of the amount. Where the currency can be chosen it opens the user's currencies first and, below, the rest of the provider's list, with search; picking one the user does not have asks to add it, and the form keeps everything typed. When what is recorded is in another currency, a line below the amount says it ("Recorded as 410,000.00 COP"), with the rate and its date ("1 USD = 4,100.00 COP · Dec 26, 2026") or why there is none.
- **Source:** SRC L34; DEC-227
- **Related:** FR-CUR-002, FR-CUR-003, FR-CUR-005, BR-CUR-007, BR-TRX-027

### UI-CUR-002 — Currencies screen

- **Where:** Settings.
- **Detail:** First the local currency, with what it is for and "Change"; then the user's other currencies, each with its rate against the local one, the day it is from and a way to remove it; "Add currency"; and when the rates were last updated, with "Update". Each change asks to confirm, says that it is being done and can stop being waited for. A currency in use is not removed, and the message names what uses it.
- **Source:** SRC L88; DEC-179, DEC-200, DEC-227
- **Related:** FR-CUR-001, FR-CUR-002, FR-CUR-003, FR-CUR-007, BR-CUR-004
