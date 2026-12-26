# STA — Statistics & reports: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-STA-001 — Statistics screen and chart types

- **Where:** Statistics.
- **Detail:** A horizontally scrollable container of chips: Balance, Outlook, Cash flow, Spending, Credit, Reports, Assets. Each section is a set of cards, each with a share icon. Chart types requested:
  - Balance trend — area chart.
  - Balance forecast — bar chart of initial balance, planned payments, expected expense, expected income, final balance; green for positive, red for negative, blue for forecast.
  - Cash flow — income and expense bars.
  - Cash flow trend — grouped bars (green income, red expenses) combined with a black net-balance line that may be curved, not only straight segments.
  - Period comparison — area chart with lines for the current period, the previous one and the same period last year; curved lines allowed.
  - Spending by category or tag — pie chart, trend bars and top 5.
  - Nature of spending — trend bars and bars of main categories.
  - Credit utilization — pie chart with the percentage, and credit balance and total limit beside it.
  - Utilization by card — one bar per card, from empty to its whole limit, with what is owed of the limit and, below, the average and highest use of the period (DEC-231).
  - Debt-to-income — pie chart with the percentage in the center, total debts and total income beside it.
  - Recurring debts — bars.
  - Money flow table — columns: Quick summary | Income | Expenses; rows: Count, Average (day), Average (record), Total.
  - Income and expense ledger — income with its total and lines below; expenses with their total and main categories below, each with its value.
  - The amount in the center of a circular chart always fits inside the ring; its whole amount is written beside the chart (BR-XCT-022).
- **Source:** SRC L195-225; DEC-226, DEC-231
- **Related:** FR-STA-001 to FR-STA-020, FR-STA-002, FR-XCT-008
