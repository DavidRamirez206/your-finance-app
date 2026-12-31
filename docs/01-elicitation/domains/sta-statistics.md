# STA — Statistics & reports

> Requirements catalog for the statistics and reports domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The statistics area and its sections (balance, outlook, cash flow, spending, credit, reports, assets),
each statistics card, the gauges, and the rules for what counts and how. Adding statistics cards to the
home is in HOM; sharing images in XCT.

## Functional requirements

### FR-STA-001 — Statistics area

- **Statement:** The user can open the statistics area, organized in the sections balance, outlook, cash flow, spending, credit, reports and assets, each made of statistics cards. Choosing a section from the navigation opens the area on that section.
- **Source:** SRC L195
- **Status:** confirmed
- **Screen notes:** UI-STA-001

### FR-STA-002 — Share a statistics card

- **Statement:** The user can share any statistics card as an image.
- **Source:** SRC L195
- **Status:** confirmed
- **Rules:** BR-XCT-011, BR-HOM-005
- **Depends on:** FR-XCT-004

### FR-STA-003 — Explanations

- **Statement:** Every statistics card offers an explanation of what it shows and how to read it.
- **Source:** SRC L206
- **Status:** confirmed
- **Depends on:** FR-XCT-008

### FR-STA-004 — Balance trend

- **Statement:** The system shall show the evolution of the overall balance over the chosen period, answering "do I have more money than before?".
- **Source:** SRC L197
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-003, BR-STA-004

### FR-STA-005 — Balance by account

- **Statement:** The system shall show how the overall balance is distributed among accounts.
- **Source:** SRC L198
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-003

### FR-STA-006 — Balance by currency

- **Statement:** The system shall show how the overall balance is distributed among currencies.
- **Source:** SRC L199
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-003

### FR-STA-007 — Planned payments by category

- **Statement:** The system shall show the planned expenses of the next period grouped by category, answering "what are my main bills in the next period?".
- **Source:** SRC L201
- **Status:** confirmed
- **Rules:** BR-STA-004

### FR-STA-008 — Planned payments timeline

- **Statement:** The system shall show when and how much must be paid during the next period, occurrence by occurrence.
- **Source:** SRC L202
- **Status:** confirmed
- **Rules:** BR-STA-004

### FR-STA-009 — Balance forecast

- **Statement:** The system shall show, for the next period, the initial balance, planned payments, expected expenses, expected income and the resulting final balance, answering "will I have enough money to pay my bills?".
- **Source:** SRC L203
- **Status:** confirmed
- **Rules:** BR-STA-005

### FR-STA-010 — Cash flow

- **Statement:** The system shall compare income and expenses for the chosen period, answering "am I spending less than I earn?". The user can also ask for the detailed cash flow (FR-STA-025). Below, how much of the income is left, the day with the largest expenses and how the net changes against the previous period.
- **Source:** SRC L205; DEC-193, DEC-234, DEC-321
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-011

### FR-STA-011 — Cash flow trend

- **Statement:** The system shall show income, expenses and net cash flow per sub-period of the chosen period, answering "in which periods did I save more or less?".
- **Source:** SRC L206
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004

### FR-STA-012 — Period comparison

- **Statement:** The system shall compare the current period with the previous period and with the same period of the previous year, for cash flow, expenses or income as the user chooses.
- **Source:** SRC L207
- **Status:** confirmed
- **Rules:** BR-STA-011

### FR-STA-013 — Spending by category or tag

- **Statement:** The system shall show where the money goes, grouped by category or by tag as the user chooses: distribution, trend over the period and the top 5 expenses.
- **Source:** SRC L209
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-013

### FR-STA-014 — Spending by nature

- **Statement:** The system shall show spending filtered by nature (all, must, need, want), with its trend and its main categories.
- **Source:** SRC L210
- **Status:** confirmed
- **Rules:** BR-STA-012

### FR-STA-015 — Credit utilization

- **Statement:** The system shall show the percentage of the total credit limit currently used, with the total credit card debt and the total credit limit.
- **Source:** SRC L212
- **Status:** confirmed
- **Rules:** BR-STA-008
- **Depends on:** FR-ACC-011

### FR-STA-016 — Utilization by credit card

- **Statement:** The system shall show, per credit card, what is owed on it now of its limit, and its average and maximum utilization over the chosen period, answering "which cards do I use most?".
- **Source:** SRC L213; DEC-231
- **Status:** confirmed
- **Rules:** BR-STA-009

### FR-STA-017 — Debt-to-income ratio

- **Statement:** The system shall show the percentage of income that goes to recurring debt payments, with total recurring debt payments and total income.
- **Source:** SRC L214; DEC-026
- **Status:** confirmed
- **Rules:** BR-STA-006, BR-STA-007

### FR-STA-018 — Recurring debt payments

- **Statement:** The system shall show the main recurring debt payments of the chosen period.
- **Source:** SRC L215
- **Status:** confirmed
- **Rules:** BR-STA-007

### FR-STA-019 — Money flow table

- **Statement:** The system shall show, for income and for expenses, the count of transactions, the average per day, the average per transaction and the total for the chosen period, answering "am I spending too much?".
- **Source:** SRC L217-219
- **Status:** confirmed
- **Rules:** BR-STA-010

### FR-STA-020 — Income and expense ledger

- **Statement:** The system shall show, in local currency, total income with its breakdown by category, and total expenses with their breakdown by main category.
- **Source:** SRC L220-225; DEC-043
- **Status:** confirmed
- **Rules:** BR-STA-002, BR-STA-003

### FR-STA-021 — Assets (net worth)

- **Statement:** The system shall show the user's net worth: what they own (positive balances of non-debt accounts and receivables) minus what they owe (debt-type account balances and payables), its trend over the chosen period, the split of assets by account type, and a liquidity indicator (cash, checking, savings and general over total assets).
- **Source:** SRC L195; DEC-016, DEC-052, DEC-310
- **Status:** confirmed
- **Rules:** BR-STA-015

### FR-STA-022 — Gauge values

- **Statement:** The system shall compute a level for each gauge (balance, cash flow, outlook, expenses, credit, receivables, payables) in one of three bands.
- **Source:** SRC L123; DEC-012, DEC-032, DEC-053
- **Status:** confirmed
- **Rules:** BR-STA-014

### FR-STA-023 — Statistics period

- **Statement:** The user can choose the period of each statistics card from the period options.
- **Source:** SRC L195
- **Status:** confirmed
- **Rules:** BR-STA-004

### FR-STA-024 — Where the income comes from

- **Statement:** The system shall show the income of the chosen period by source: each source with its part and the total, grouped by category, by payer or by tag as the user chooses.
- **Source:** DEC-233
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004
- **Screen notes:** UI-STA-001

### FR-STA-025 — Detailed cash flow

- **Statement:** The user can activate a detailed cash flow for the chosen period: the everyday money at its start, everything that moved it, grouped in operating, investing and financing activities, and the everyday money at its end. It stays active until the user turns it off.
- **Source:** DEC-234
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-016
- **Screen notes:** UI-STA-001

### FR-STA-026 — Small expenses

- **Statement:** The user can view, for the chosen period, what their small expenses add up to: the total, how many they are, their part of everything spent, how much of them went to categories of nature want, what they would come to in a year at the same pace, and the amount and number of each category. The user can choose up to which amount an expense is small, and go back to the suggested limit.
- **Source:** DEC-237
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-017
- **Screen notes:** UI-STA-001

### FR-STA-027 — Advice from the user's behavior

- **Statement:** The system shall advise the user from what they recorded: what their figures suggest changing or keeping, why, and where to do it, the most pressing first. The user can hide a piece of advice for 30 days and bring back the hidden ones. Before the user records borrowed money, the system shall warn them when their money is not enough or their debts already take too much of their income, without preventing it.
- **Source:** DEC-238
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-014, BR-STA-018
- **Screen notes:** UI-STA-002

## Business rules

### BR-STA-001 — What statistics include

- **Rule:** Statistics include only accounts not excluded from statistics, with their planned payments and installments, and only non-deleted transactions.
- **On violation:** —
- **Source:** SRC L56; DEC-035, DEC-320
- **Status:** confirmed
- **Applies to:** FR-ACC-013, FR-STA-004, FR-STA-005, FR-STA-006, FR-STA-007, FR-STA-008, FR-STA-009, FR-STA-010, FR-STA-011, FR-STA-013, FR-STA-017, FR-STA-018, FR-STA-022, FR-STA-027

### BR-STA-002 — How transactions are classified

- **Rule:** Transfers (including installment principal and cash advances) are never income or expense; a transfer with an excluded account changes only the included account's balance figures. Debt transactions are never income or expense. Installment interest is an expense. A credit card purchase is an expense when recorded. An expense counts for what did not come back by refunds or cashback, which are not income (BR-TRX-031).
- **On violation:** —
- **Source:** SRC L193; DEC-035, DEC-046
- **Status:** confirmed
- **Applies to:** FR-STA-010, FR-STA-011, FR-STA-013, FR-STA-020

### BR-STA-003 — Conversion to local currency

- **Rule:** Income, expenses and other flows are converted with the rate of each transaction's date. Balances (overall balance, balance by account or currency, net worth) follow BR-CUR-006.
- **On violation:** —
- **Source:** DEC-006, DEC-047
- **Status:** confirmed
- **Applies to:** FR-STA-004 to FR-STA-006, FR-STA-010, FR-STA-011, FR-STA-013, FR-STA-020

### BR-STA-004 — Period options

- **Rule:** Period options are those of BR-HOM-002; outlook statistics cards use the next 7 days, 30 days, this month (remaining) or next month. The next 7 and 30 days start today and include it. Sub-periods for trends are days for periods up to 31 days, weeks up to 12 weeks, months up to 1 year and years beyond; they follow the calendar (weeks from Monday, months from the month start day) and are cut at the limits of the period, so the first and the last can be partial.
- **On violation:** —
- **Source:** SRC L195; DEC-072, DEC-073
- **Status:** assumed
- **Assumption:** The source says each statistics card can be filtered without listing options; these are team proposals.
- **Applies to:** FR-STA-004, FR-STA-007, FR-STA-008, FR-STA-010, FR-STA-011, FR-STA-023

### BR-STA-005 — Balance forecast

- **Rule:** Final balance = initial balance − planned expenses + planned income − expected expenses + expected income, for the next period. The initial balance is the current liquid balance: cash, checking, savings and general accounts included in statistics. What credit cards and loans owe is not in it, so it counts once, in the installments that pay it. When the period starts after today, the initial balance is the final balance of the forecast of the days until then. What is planned is what is due in the period (BR-STA-019). Expected income (expenses) = average monthly income (expenses) of the last 3 complete months (or of the one or two available, DEC-071) that did not come from planned payments × days in the forecast period ÷ 30. A purchase in more than one installment is not an expected expense: its installments are planned expenses.
- **On violation:** With less than one complete month of history, expected amounts are 0 and the card says the estimate is not yet available.
- **Source:** SRC L203; DEC-054, DEC-236, DEC-310, DEC-320
- **Status:** confirmed
- **Applies to:** FR-STA-009

### BR-STA-006 — Debt-to-income ratio

- **Rule:** ratio = recurring debt payments of the period ÷ income of the period × 100. Income uses the gross amount where recorded and the net amount otherwise; the statistic states which.
- **On violation:** With no income in the period, the ratio is shown as not available.
- **Source:** SRC L214; DEC-026
- **Status:** confirmed
- **Applies to:** FR-STA-017

### BR-STA-007 — Recurring debt payments

- **Rule:** Recurring debt payments are the installments (principal plus interest) of credit card, loan and mortgage plans due in the period, plus recurring planned payments in the "Loans, interest" category.
- **On violation:** —
- **Source:** SRC L214-215
- **Status:** assumed
- **Assumption:** The source does not define which payments count; team proposal.
- **Applies to:** FR-STA-017, FR-STA-018

### BR-STA-008 — Credit utilization

- **Rule:** utilization = Σ debt of credit card accounts ÷ Σ credit limits × 100, over included credit card accounts, today.
- **On violation:** With no credit card accounts, the card is shown as not available.
- **Source:** SRC L212
- **Status:** confirmed
- **Applies to:** FR-STA-015

### BR-STA-009 — Utilization by credit card

- **Rule:** For each credit card: average and maximum of its end-of-day utilization (debt ÷ limit × 100) over the chosen period. The limit of a day is the one in force at the end of that day: the latest recorded limit change at or before that moment; for days before the first record, the current limit (DEC-164). Its utilization now is what it owes now ÷ its current limit × 100. Each card is measured against its own limit (DEC-231).
- **On violation:** —
- **Source:** SRC L213; DEC-164, DEC-231
- **Status:** assumed
- **Assumption:** The source asks for average and maximum without defining them.
- **Applies to:** FR-STA-016

### BR-STA-010 — Money flow table

- **Rule:** Count = number of transactions; average per day = total ÷ days of the period that have gone by, today included; average per transaction = total ÷ count; total = sum; computed separately for income and for expenses.
- **On violation:** With a count of 0, averages are shown as not available.
- **Source:** SRC L218-219; DEC-321
- **Status:** confirmed
- **Applies to:** FR-STA-019

### BR-STA-011 — Period comparison

- **Rule:** The previous period is the one of equal length immediately before; the same period last year is shifted by one year. Values are cumulative day by day so that the three lines can be compared at the same point. While the current period has not ended, its line goes up to today, and one figure of it is compared with that of as many days of the previous period as have gone by.
- **On violation:** —
- **Source:** SRC L207; DEC-193, DEC-321
- **Status:** assumed
- **Assumption:** Cumulative comparison is a team proposal.
- **Applies to:** FR-STA-010, FR-STA-012

### BR-STA-012 — Nature of an expense

- **Rule:** An expense takes the nature of its subcategory, or of its category when it has no subcategory.
- **On violation:** —
- **Source:** SRC L210, L280
- **Status:** confirmed
- **Applies to:** FR-STA-014

### BR-STA-013 — Top 5 expenses

- **Rule:** The top 5 are the five largest expense transactions of the period in local currency, within the chosen category or tag view.
- **On violation:** —
- **Source:** SRC L209
- **Status:** assumed
- **Assumption:** "Top 5 gastos" could also mean categories; transactions are proposed because categories are already shown.
- **Applies to:** FR-STA-013

### BR-STA-014 — Gauge formulas

- **Rule:** Liquid balance = balances of cash, checking, savings and general accounts, with what their pockets hold. Averages use the last 3 complete months, or the one or two available (DEC-071). Bands are low / medium / good:
  - Cushion ("Respaldo", called balance until DEC-169): liquid balance ÷ average monthly expenses, in months. Low < 1, medium 1 to < 3, good ≥ 3.
  - Cash flow: (income − expenses) ÷ income of the current month. Low < 0%, medium 0% to < 20%, good ≥ 20%.
  - Outlook: (liquid balance + planned and expected income of the next 30 days) ÷ (planned payments + expected expenses of the next 30 days), both as the forecast has them (BR-STA-005). Low < 1, medium 1 to < 1.2, good ≥ 1.2.
  - Expenses: expenses so far this month ÷ (average monthly expenses × elapsed fraction of the month). Low > 110%, medium 90% to 110%, good < 90%.
  - Credit: credit utilization (BR-STA-008). Low > 50%, medium 30% to 50%, good < 30%.
  - Receivables: overdue lent debts ÷ outstanding lent debts. Low > 25%, medium > 0% to 25%, good 0%.
  - Payables: debt-to-income ratio (BR-STA-006). Low > 43%, medium 36% to 43%, good < 36%.
- **On violation:** A gauge whose formula has no data (no expenses, no income, no credit cards, no lent debts) is shown as not available.
- **Source:** SRC L123; DEC-012, DEC-053, DEC-253, DEC-310, DEC-320
- **Status:** confirmed
- **Applies to:** FR-HOM-014, FR-STA-022

### BR-STA-015 — Asset and liability classification

- **Rule:** Assets: positive balances of general, cash, checking, savings, bonus, insurance and investment accounts, what credit card accounts have in favor of the user, plus outstanding lent debts. Liabilities: debts of credit card, loan and mortgage accounts, plus outstanding borrowed debts not tracked in those accounts. Net worth = assets − liabilities. A past point of the trend takes each account and each debt with a person as it stood at the end of that day: a debt counts its outstanding amount without the movements made after that day (repayments, increases and, for a linked debt, accepted adjustments), 0 if it did not exist yet, at that day's rate (DEC-165, BR-CUR-006).
- **On violation:** —
- **Source:** DEC-016, DEC-052, DEC-165, DEC-320
- **Status:** confirmed
- **Applies to:** FR-STA-021

### BR-STA-016 — Detailed cash flow

- **Rule:** Everyday money is the balance of the accounts included in statistics that are neither insurance, investment, credit card, loan nor mortgage accounts. Each transaction of the user counts by what it added to that money or took from it: income and expenses, by category, are operating activities; lending, being paid back and transfers to or from any other account that is not everyday money are investing activities; borrowing, paying back and transfers to or from credit card, loan and mortgage accounts are financing activities. A transfer between everyday accounts is no activity. Three more lines appear when they are not 0: the balance with which accounts were created in the period, what other members recorded in joint accounts, and the change in the value of other currencies, which is what is left to explain. Start + activities + those lines = end. The start is the balance at the end of the day before the period and the end that of its last day, or of today when the period is still running, each at the rate of its day (BR-CUR-006). Expenses recorded in credit card, loan and mortgage accounts are not part of it and their total is told apart.
- **On violation:** An account without a rate for those days is left out whole.
- **Source:** DEC-234
- **Status:** confirmed
- **Applies to:** FR-STA-025

### BR-STA-017 — What a small expense is

- **Rule:** A small expense is an expense included in statistics, recorded by hand and not from a planned payment, an installment or a debt, whose amount in local currency does not exceed the limit. The limit is an amount from 0.01 to 999,999,999.99 that the user chooses; it is kept with the currency it was chosen in and is used while that is the local currency. Without a chosen limit, the suggested one is used: the lower median of the expenses recorded by hand in the last 90 days, today included, or of all of them when there are none in those days, rounded up to 1, 2 or 5 followed by zeros. The yearly figure is the total × 365 ÷ the days of the period gone by, counted from the later of its first day and the day of the first transaction of the user, and exists only from 7 days on.
- **On violation:** A limit outside its bounds is rejected.
- **Source:** DEC-237
- **Status:** confirmed
- **Applies to:** FR-STA-026

### BR-STA-018 — When each piece of advice applies

- **Rule:** The period is the last 90 days, today included, or since the first transaction when it is later. What compares income and expenses waits until the period has 30 days. In this order:
  1. Borrowing to cover expenses: expenses exceed income and the user borrowed from people, banks or credit cards in the period; mortgages do not count.
  2. Payments not covered: what has to be paid up to 30 days from today, overdue payments included, exceeds the liquid balance plus the planned income pending up to then. It is the planned payments and what each credit card asks for in those days (BR-ACC-038), with its installments counted once. A planned expense charged to a credit card counts on the day the card asks for it. In a card without its days nobody knows when it is paid, so what it owes without installments counts, and a planned expense counts on its date. A planned transfer is not one more payment.
  3. Spending more than earned: expenses exceed an income greater than 0, without borrowing.
  4. Debts that weigh: debt-to-income ratio above 43% (BR-STA-006).
  5. High credit use: credit utilization above 50% (BR-STA-008).
  6. Budget exceeded: only the one with the highest percentage used.
  7. Budget that will be exceeded: at risk (BR-BUD-006), not exceeded and with days left; only the one with the highest percentage used, with what is left ÷ the days after today.
  8. No cushion: the liquid balance is below the average monthly expenses; the days it covers are liquid balance × 30 ÷ that average, rounded down.
  9. Income not recorded: there are expenses and no income in the period.
  10. Many wants: expenses in categories of nature want above 30% of the income, unless 20% or more of the income was kept.
  11. Small expenses that add up: in the last 30 days they are at least 10% of everything spent (BR-STA-017), unless 20% or more of the income was kept.
  12. Saving well: 20% or more of the income was kept and none of 1 to 4 applies.
  Advice hidden on a day returns 30 days later if it still applies. Before borrowing, the first of 1, 3 and 4 that applies is shown, hidden or not.
- **On violation:** —
- **Source:** DEC-238, DEC-053, DEC-320
- **Status:** confirmed
- **Applies to:** FR-STA-027

### BR-STA-019 — What is due in an outlook period

- **Rule:** A pending occurrence is overdue when its date is before today. What is due in an outlook period is the pending occurrences whose date is in it and, when today is in the period, the overdue ones too, which still have to be paid. A period that starts after today has only its own.
- **On violation:** —
- **Source:** SRC L201-203; DEC-320
- **Status:** confirmed
- **Applies to:** FR-HOM-011, FR-STA-007, FR-STA-008, FR-STA-009, FR-STA-022, FR-STA-027

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L206 | Explanations are available almost everywhere, not only in statistics. | UX |
| SRC L90 | Statistics over 5 years must stay responsive. | performance |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-DBT-002 | Debts | Debts are neutral to wealth. |
| BR-ACC-016 | Accounts | Installment recording. |
| BR-HOM-002 | Home | Period options. |
| FR-CUR-006 | Currencies | Conversion. |
| BR-XCT-011 | Cross-cutting | Shared images hide amounts. |
