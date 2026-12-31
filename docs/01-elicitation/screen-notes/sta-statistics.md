# STA — Statistics & reports: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-STA-001 — Statistics screen and chart types

- **Where:** Statistics.
- **Detail:** A horizontally scrollable container of chips: Balance, Outlook, Cash flow, Spending, Credit, Reports, Assets. Each section is a set of cards, each with a share icon. The cards of a section come together, whole; one that takes longer than 0.4 seconds shows its title and a bar in motion until it is ready (DEC-322). Chart types requested:
  - Balance trend — area chart.
  - Balance forecast — bar chart of initial balance, planned payments, expected expense, expected income, final balance; green for positive, red for negative, blue for forecast.
  - Cash flow — income and expense bars. A switch above it, "Detailed cash flow", with one line that says what it shows, also on the home (DEC-234, DEC-249). The detailed one has a bar for the start, each activity and the end; below, in the same order, each total with the dot of its bar and its meaning in plain words, its lines with their amounts, and at the end how much was bought with credit.
  - Where the income comes from — ring of the five largest sources and the rest together, its legend, the total and one bar per source; three chips: by category, by payer and by tag (DEC-233). Without income, how to have it.
  - Cash flow trend — grouped bars (green income, red expenses) combined with a black net-balance line that may be curved, not only straight segments.
  - Period comparison — area chart with lines for the current period, the previous one and the same period last year, on one scale; curved lines allowed. A line that ends before the others has a dot at its end (DEC-321).
  - Spending by category or tag — pie chart, trend bars and top 5.
  - Small expenses — the total in large, one line for each other figure, one bar for each of the five largest categories with how many it has, and the others together; below, up to how much an expense is small, which opens its choice with where the suggested one comes from. On the home the limit is only told. Without small expenses it says so with the limit; without any expense, what the card is for (DEC-237).
  - Nature of spending — trend bars and bars of main categories.
  - Credit utilization — pie chart with the percentage, and credit balance and total limit beside it.
  - Utilization by card — one bar per card, from empty to its whole limit, with what is owed of the limit and, below, the average and highest use of the period (DEC-231).
  - Debt-to-income — pie chart with the percentage in the center, total debts and total income beside it.
  - Recurring debts — bars.
  - Money flow table — columns: Quick summary | Income | Expenses; rows: Count, Average (day), Average (record), Total.
  - Income and expense ledger — income with its total and lines below; expenses with their total and main categories below, each with its value.
  - The amount in the center of a circular chart always fits inside the ring; its whole amount is written beside the chart (BR-XCT-022).
- **Source:** SRC L195-225; DEC-226, DEC-231, DEC-233, DEC-234, DEC-237, DEC-322
- **Related:** FR-STA-001 to FR-STA-020, FR-STA-024, FR-STA-025, FR-STA-026, FR-STA-002, FR-XCT-008

### UI-STA-002 — Advice

- **Where:** Home, above the gauges; Statistics, section "Advice"; choice of who lends the money.
- **Detail:** A card for each piece of advice: icon of the area it is about, in red when it presses, green when it is good news; a title in plain words; the reason with its figures; a link to where something can be done, and a cross that hides it for 30 days. The home shows only the first one, with a link to all of them and how many they are; without advice, no card. The section starts by saying where the advice comes from and that it is a guide, and ends with a link that brings the hidden ones back; without advice it says so, or that it needs 30 days. When borrowing, the card goes above the choices and cannot be hidden.
- **Source:** DEC-238
- **Related:** FR-STA-027
