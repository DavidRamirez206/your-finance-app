# STA — Statistics & reports: specification

> Detailed specification of the statistics and reports domain.
> Requirements: `../01-elicitation/domains/sta-statistics.md`.

## 1. Overview

The statistics area answers the user's questions about their money in seven sections — balance,
outlook, cash flow, spending, credit, reports and assets — plus the gauges shown on the home. Every
figure follows the same rules: only accounts not excluded from statistics, only non-deleted
transactions, transfers and debts never counted as income or expense, flows converted at their date's
rate and balances at the rate of the day shown.

Depends on: ACC, TRX, CUR, CAT, TAG, DBT, PLN. Feeds: HOM.

### Reference data set S1

Several acceptance criteria use this data set. Local currency COP, month start day 1, today 2026-03-31,
period "this month" = March 2026 (31 days), latest rate 1 USD = 4,000.00 COP.

| Account | Type | Balance today | Notes |
|---|---|---|---|
| Checking | checking | 3,000,000.00 | |
| Savings | savings | 6,000,000.00 | |
| Wallet | cash | 200,000.00 | |
| Dollars | savings | 500.00 USD (2,000,000.00 COP) | |
| Visa | credit card | −600,000.00 | limit 2,000,000.00 |
| MasterCard | credit card | −300,000.00 | limit 3,000,000.00 |
| Car loan | loan | −8,000,000.00 | installment 888,487.89 due 2026-03-28, pending |
| Old | checking | 1,000,000.00 | excluded from statistics |

March transactions (all in COP, all in included accounts unless stated):

| Kind | Detail | Amount |
|---|---|---|
| income | Salary, invoices — gross 6,000,000.00 | 5,000,000.00 |
| income | Sale | 1,000,000.00 |
| expense | Groceries (need), tag Family | 800,000.00 |
| expense | Restaurant, fast food (want), tag Family | 400,000.00 |
| expense | Rent (must), from a planned payment | 1,500,000.00 |
| expense | Internet (need) | 100,000.00 |
| expense | Loans, interest (must) — Visa installment confirmed (principal 400,000.00 as transfer) | 24,000.00 |
| transfer | Checking → Savings | 1,000,000.00 |
| transfer | Checking → Visa (installment principal) | 400,000.00 |
| debt | lent to Luis from Wallet, due 2026-03-20, still outstanding | 300,000.00 |
| expense | in "Old" (excluded) | 250,000.00 |

Derived: March income 6,000,000.00; March expenses 2,824,000.00; liquid balance (cash, checking,
savings; S1 has no general account) 11,200,000.00; overall balance 2,300,000.00. Average monthly expenses of December–February:
2,800,000.00.

## 2. Entities

Statistics store no data of their own; they are computed from accounts, transactions, debts and
planned payments. Each statistics card has:

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| kind | Which statistic | enum | yes | one per FR-STA-004 to FR-STA-022, FR-STA-024 and FR-STA-026 | — | system |
| period | Period shown | enum + dates | yes | BR-STA-004 | this month (outlook: next 30 days) | user |
| view | Internal choice of some cards | enum | no | categories/tags; categories/payers/tags; cash flow/expenses/income; nature; simple/detailed cash flow | first option | user |

The chosen period and view of each card are kept per user.

## 3. States

Gauges have three bands (low, medium, good) per BR-STA-014; a gauge without data is "not available".
No other lifecycle.

## 4. Domain invariants

- BR-STA-001 — Excluded accounts and deleted transactions never count.
- BR-STA-002 — Transfers and debt transactions are never income or expense; installment interest is.
- BR-STA-003 — Flows at their date's rate; balances at the rate of the day they refer to.

## 5. Events and notifications

None; statistics are recomputed whenever their inputs change.

## 6. Permissions

Private to the owner.

## 7. Functional requirements

### FR-STA-001 — Statistics area

**Description:** Seven sections of statistics cards, reachable by section.

**Actor:** user · **Trigger:** opening statistics or a section from the navigation or a gauge

**Preconditions**
- None.

**Main flow**
1. The system opens the area on the requested section (balance by default).
2. Each section lists its cards: balance (FR-STA-004 to 006), outlook (007 to 009), cash flow (010 to 012, 024, 025), spending (013, 014), credit (015 to 018), reports (019, 020), assets (021).

**Alternative and error flows**
- **A1 — No data yet**: cards show an empty state explaining what will appear.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| section | enum | yes | seven sections | balance | — |

**Acceptance criteria**

- **AC-STA-001-01 — Open on a section**
  Given the gauges card
  When the user selects the credit gauge
  Then the statistics area opens on the credit section
- **AC-STA-001-02 — Eight sections (DEC-168)**
  Given the statistics area
  When the user looks at the sections
  Then they are gauges, balance, outlook, cash flow, spending, credit, reports and assets; the gauges section explains how each gauge is computed

**Edge cases**
- A new user sees empty states, never errors.

**Traceability:** FR-STA-001 · SRC L195

### FR-STA-002 — Share a statistics card

**Description:** Any statistics card can be shared as an image; adding to the home happens only from the home.

**Actor:** user · **Trigger:** sharing a card

**Preconditions**
- None.

**Main flow**
1. The user shares the card; the image follows BR-XCT-011.
2. The statistics area offers no "add to home" action (BR-HOM-005).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| card | reference | yes | — | — | BR-XCT-011 |

**Acceptance criteria**

- **AC-STA-002-01 — Hidden amounts in the image (BR-XCT-011)**
  Given hide amounts on
  When the user shares the cash flow card
  Then the image masks every amount
- **AC-STA-002-02 — No add-to-home here (BR-HOM-005)**
  Given the statistics area
  When the user looks at a card's actions
  Then share is available and adding to the home is not

**Edge cases**
- None.

**Traceability:** FR-STA-002 · BR-XCT-011, BR-HOM-005 · DEC-028 · SRC L195

### FR-STA-003 — Explanations

**Description:** Each card explains what it shows and how to read it.

**Actor:** user · **Trigger:** asking for the explanation

**Preconditions**
- None.

**Main flow**
1. The system shows the card's question (for example "Am I spending less than I earn?"), what each element means and the formula in plain words.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | — |

**Acceptance criteria**

- **AC-STA-003-01 — Gauge explanation**
  Given the balance gauge
  When the user asks for its explanation
  Then it says it measures how many months of usual expenses the available money covers, and gives the band limits 1 and 3 months

**Edge cases**
- None.

**Traceability:** FR-STA-003 · SRC L206

### FR-STA-004 — Balance trend

**Description:** Evolution of the overall balance over the period.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. For each sub-period end (BR-STA-004), the system computes the overall balance of included accounts (BR-STA-001), converting with that day's rate (BR-STA-003).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-004-01 — Last point (BR-STA-001, BR-STA-003)**
  Given data set S1
  When the trend for this month is shown
  Then its point for 2026-03-31 is 2,300,000.00, without "Old"
- **AC-STA-004-02 — Sub-periods (BR-STA-004)**
  Given the period "6 months"
  When the trend is shown
  Then it has one point per month

**Edge cases**
- Days before the first account have no point.

**Traceability:** FR-STA-004 · BR-STA-001, BR-STA-003, BR-STA-004 · DEC-047 · SRC L197

### FR-STA-005 — Balance by account

**Description:** Distribution of the overall balance by account.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system lists each included account's balance in local currency (BR-STA-001, BR-STA-003), positive and negative separately.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-001, BR-STA-003 |

**Acceptance criteria**

- **AC-STA-005-01 — Distribution (BR-STA-001, BR-STA-003)**
  Given data set S1
  When the card is shown
  Then it lists Savings 6,000,000.00, Checking 3,000,000.00, Dollars 2,000,000.00, Wallet 200,000.00, MasterCard −300,000.00, Visa −600,000.00 and Car loan −8,000,000.00, and not "Old"

**Edge cases**
- Debt-type accounts appear as negative contributions.

**Traceability:** FR-STA-005 · BR-STA-001, BR-STA-003 · SRC L198

### FR-STA-006 — Balance by currency

**Description:** Distribution of the overall balance by currency.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system groups included accounts by currency and shows each total in its currency and in local currency (BR-STA-003).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-001, BR-STA-003 |

**Acceptance criteria**

- **AC-STA-006-01 — By currency (BR-STA-001, BR-STA-003)**
  Given data set S1
  When the card is shown
  Then USD shows 500.00 USD = 2,000,000.00 COP and COP shows 300,000.00

**Edge cases**
- None.

**Traceability:** FR-STA-006 · BR-STA-001, BR-STA-003 · SRC L199

### FR-STA-007 — Planned payments by category

**Description:** Upcoming planned expenses grouped by category.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system adds the planned expenses due in the outlook period (BR-STA-004, BR-STA-019) by category.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | next 7 days, next 30 days, rest of this month, next month | next 30 days | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-007-01 — Grouped (BR-STA-004)**
  Given pending in the next 30 days: Rent 1,500,000.00 (Housing), Electricity 120,000.00 (Housing), Gym 90,000.00 (Life & entertainment)
  When the card is shown
  Then Housing is 1,620,000.00 and Life & entertainment 90,000.00
- **AC-STA-007-02 — What is overdue still has to be paid (BR-STA-019)**
  Given today 2026-04-10, and pending Rent 1,500,000.00 (Housing) due 04-05 and Electricity 120,000.00 (Housing) due 04-20
  When the card is shown for the next 30 days
  Then Housing is 1,620,000.00; for next month nothing is due
- **AC-STA-007-03 — An excluded account (BR-STA-001)**
  Given Electricity 120,000.00 planned in "Savings", and a credit card with a pending installment of 300,000.00, both due in 5 days
  When the card is excluded from statistics
  Then the outlook goes from 420,000.00 to 120,000.00, and the recurring debt payments from 300,000.00 to 0.00

**Edge cases**
- Skipped and confirmed occurrences are not upcoming.

**Traceability:** FR-STA-007 · BR-STA-001, BR-STA-004, BR-STA-019 · DEC-320 · SRC L201

### FR-STA-008 — Planned payments timeline

**Description:** When and how much must be paid.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system lists the planned expenses due in the outlook period (BR-STA-019) by date, with amounts and a running total. The overdue ones are marked, and go first.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | as FR-STA-007 | next 30 days | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-008-01 — Timeline (BR-STA-004)**
  Given the occurrences of AC-STA-007-01 due 04-01 (Rent), 04-05 (Electricity), 04-10 (Gym)
  When the timeline is shown
  Then it lists them in that order with running totals 1,500,000.00, 1,620,000.00 and 1,710,000.00
- **AC-STA-008-02 — Next month (BR-STA-019)**
  Given today 2026-04-10, and pending Rent due 04-05, Electricity due 04-20 and Gym due 05-10
  When the timeline is shown for next month
  Then it lists only Gym, not overdue; for the rest of this month it lists Rent, overdue, and then Electricity

**Edge cases**
- What is due today is not overdue.

**Traceability:** FR-STA-008 · BR-STA-004, BR-STA-019 · DEC-320 · SRC L202

### FR-STA-009 — Balance forecast

**Description:** Initial balance, planned payments, expected expenses and income, final balance.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system computes the forecast for the outlook period with BR-STA-005, and says when its initial balance is expected too.

**Alternative and error flows**
- **A1 — Less than one month of history** (BR-STA-005): expected amounts are 0 and the card says so.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | as FR-STA-007 | next 30 days | BR-STA-005 |

**Acceptance criteria**

- **AC-STA-009-01 — Forecast (BR-STA-005)**
  Given liquid balance 11,200,000.00; next 30 days planned expenses 2,804,487.89 and planned income 5,000,000.00; non-planned monthly averages of the last 3 complete months: expenses 1,300,000.00 and income 1,000,000.00
  When the forecast for the next 30 days is shown
  Then the final balance is 13,095,512.11
- **AC-STA-009-02 — No history (BR-STA-005)**
  Given a user registered 20 days ago
  When the forecast is shown
  Then expected income and expenses are 0 and the card says the estimate is not yet available
- **AC-STA-009-03 — A purchase in installments counts once (BR-STA-005)**
  Given one complete month in which the user bought a television of 1,200,000.00 with "Visa" in 12 installments, a dinner of 50,000.00 with "Visa" in one, and groceries of 300,000.00 from "Checking"; the next installment, of 124,000.00, is due within the next 30 days
  When the forecast for the next 30 days is shown
  Then the expected expenses are 350,000.00 and the planned ones 124,000.00
- **AC-STA-009-04 — Next month starts from the end of this one (BR-STA-005)**
  Given today 2026-01-05, a liquid balance of 3,000,000.00, "Rent" of 1,200,000.00 due 01-20 and 02-20, "Salary" of 2,500,000.00 due 01-30, and other expenses of 300,000.00 a month
  When the forecast for next month is shown
  Then it starts from 4,030,000.00, said to be expected, and ends with 2,550,000.00; without a month of history, from 4,300,000.00 and with 3,100,000.00
- **AC-STA-009-05 — An overdue payment is still to be paid (BR-STA-019)**
  Given a liquid balance of 2,000,000.00 and "Rent" of 1,200,000.00 due yesterday and not confirmed
  When the forecast for the next 30 days is shown
  Then the planned expenses are 1,200,000.00 and the final balance 800,000.00; next month starts from 800,000.00 and does not count it again

**Edge cases**
- Period "next 7 days" scales the averages by 7 ÷ 30.
- With one or two complete months of history, the averages use those months (DEC-071).

**Traceability:** FR-STA-009 · BR-STA-005, BR-STA-019 · DEC-054, DEC-236, DEC-320 · SRC L203

### FR-STA-010 — Cash flow

**Description:** Income versus expenses of the period.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system adds income and expenses of included accounts in the period (BR-STA-001, BR-STA-002), converted per BR-STA-003, and shows both and their difference.
2. The system shows the change of the net against the previous period (BR-STA-011, DEC-193).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-010-01 — March cash flow (BR-STA-001, BR-STA-002)**
  Given data set S1
  When the cash flow for this month is shown
  Then income is 6,000,000.00, expenses 2,824,000.00 and net 3,176,000.00; transfers, the loan to Luis and the expense in "Old" are not counted
- **AC-STA-010-02 — Foreign currency at its date (BR-STA-003)**
  Given an extra expense of 10.00 USD on 2026-03-02 when 1 USD = 3,900.00
  When March cash flow is shown
  Then it adds 39,000.00 to expenses
- **AC-STA-010-03 — Period options (BR-STA-004)**
  Given the cash flow card
  When the user chooses the period
  Then today, this week, this month, last month, this year, 7 days, 30 days, 12 weeks, 6 months, 1 year and 5 years are offered
- **AC-STA-010-04 — A month that has not ended (BR-STA-011)**
  Given today 2026-03-05, expenses of 200,000.00 on 02-03 and 150,000.00 on 03-04, and an income of 3,000,000.00 on 02-28
  When the cash flow for this month is shown
  Then its net of −150,000.00 is compared with the −200,000.00 of 1 to 5 February, 50,000.00 better, and it says that the same days are compared; last month is compared with the whole of January

**Edge cases**
- A period without data shows 0.00 for both.

**Traceability:** FR-STA-010 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-011 · DEC-193, DEC-321 · SRC L205

### FR-STA-011 — Cash flow trend

**Description:** Income, expenses and net per sub-period.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system splits the period into sub-periods (BR-STA-004) and computes FR-STA-010 for each.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | 6 months | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-011-01 — Monthly bars (BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004)**
  Given data set S1 and the period "6 months"
  When the trend is shown
  Then the March bar shows income 6,000,000.00, expenses 2,824,000.00 and net 3,176,000.00
- **AC-STA-011-02 — Sub-period granularity (BR-STA-004)**
  Given the period "7 days"
  When the trend is shown
  Then it has 7 daily sub-periods

**Edge cases**
- The current sub-period is partial and marked as such.
- Sub-periods follow the calendar and are cut at the limits of the period: "6 months" has six sub-periods on the last day of a month and seven, the first one partial, on other days (DEC-072).

**Traceability:** FR-STA-011 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004 · SRC L206

### FR-STA-012 — Period comparison

**Description:** Current period versus previous and same period last year.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The user picks the view (cash flow, expenses, income).
2. The system computes cumulative daily values for the three periods (BR-STA-011).

**Alternative and error flows**
- **A1 — No data last year**: that line is absent.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| view | enum | yes | cash flow, expenses, income | cash flow | BR-STA-011 |

**Acceptance criteria**

- **AC-STA-012-01 — Comparison periods (BR-STA-011)**
  Given period "this month" = March 2026
  When the comparison is shown
  Then the lines are March 2026, February 2026 and March 2025
- **AC-STA-012-02 — Cumulative values (BR-STA-011)**
  Given March expenses of 100,000.00 on day 1 and 200,000.00 on day 3
  When the expenses view is shown
  Then the current line is 100,000.00 on days 1–2 and 300,000.00 from day 3
- **AC-STA-012-03 — A month that has not ended (BR-STA-011)**
  Given the expenses of AC-STA-012-02 and today 2026-03-04
  When the expenses view is shown
  Then the current line has the 4 days gone by, up to 300,000.00, and those of February 2026 and March 2025 have 28 and 31

**Edge cases**
- Comparing day 31 of March with February: February's line ends at its last day.

**Assumptions**
- Cumulative comparison is a team proposal.

**Traceability:** FR-STA-012 · BR-STA-011 · DEC-321 · SRC L207

### FR-STA-013 — Spending by category or tag

**Description:** Where the money goes: distribution, trend and top 5.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The user picks categories or tags.
2. The system groups expenses of the period (BR-STA-001, BR-STA-002, BR-STA-003) by top-level category or by tag, shows the trend and the 5 largest expenses (BR-STA-013).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| view | enum | yes | categories, tags | categories | — |

**Acceptance criteria**

- **AC-STA-013-01 — By category (BR-STA-001, BR-STA-002, BR-STA-003)**
  Given data set S1
  When the categories view of this month is shown
  Then Housing 1,500,000.00, Food & drinks 1,200,000.00, Communication, PC 100,000.00 and Financial expenses 24,000.00
- **AC-STA-013-02 — By tag**
  Given data set S1
  When the tags view is shown
  Then Family is 1,200,000.00 and untagged expenses are 1,624,000.00
- **AC-STA-013-03 — Top 5 (BR-STA-013)**
  Given data set S1
  When the top 5 is shown
  Then it is Rent 1,500,000.00, Groceries 800,000.00, Restaurant 400,000.00, Internet 100,000.00 and interest 24,000.00

**Edge cases**
- An expense with two tags counts in both tag groups; tag totals can exceed total expenses.

**Traceability:** FR-STA-013 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-013 · SRC L209

### FR-STA-014 — Spending by nature

**Description:** Must, need and want spending, with trend and main categories.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The user picks all, must, need or want.
2. The system resolves each expense's nature (BR-STA-012) and shows totals, trend and main categories.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| view | enum | yes | all, must, need, want | all | BR-STA-012 |

**Acceptance criteria**

- **AC-STA-014-01 — Natures (BR-STA-012)**
  Given data set S1
  When the card is shown for this month
  Then must 1,524,000.00, need 900,000.00, want 400,000.00
- **AC-STA-014-02 — Category nature when no subcategory (BR-STA-012)**
  Given an expense of 50,000.00 in the category "Transportation" (need) without subcategory
  When natures are computed
  Then it counts as need

**Edge cases**
- Nature "none" expenses appear only under "all".

**Traceability:** FR-STA-014 · BR-STA-012 · SRC L210

### FR-STA-015 — Credit utilization

**Description:** Percentage of total credit limits in use.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- At least one included credit card account.

**Main flow**
1. The system computes BR-STA-008 and shows the percentage, total debt and total limit.

**Alternative and error flows**
- **A1 — No credit cards** (BR-STA-008): not available.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-008 |

**Acceptance criteria**

- **AC-STA-015-01 — Utilization (BR-STA-008)**
  Given data set S1
  When the card is shown
  Then utilization is 18% with debt 900,000.00 and limit 5,000,000.00
- **AC-STA-015-02 — No cards (BR-STA-008)**
  Given a user without credit cards
  When the card is shown
  Then it says it is not available

**Edge cases**
- A card with positive balance contributes 0 debt.

**Traceability:** FR-STA-015 · BR-STA-008 · SRC L212

### FR-STA-016 — Utilization by credit card

**Description:** What is owed now on each card of its limit, and its average and maximum utilization over the period.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- At least one included credit card.

**Main flow**
1. For each card the system computes its utilization now, and the daily end-of-day one with its average and maximum (BR-STA-009).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | BR-STA-009 |

**Acceptance criteria**

- **AC-STA-016-01 — Average and maximum (BR-STA-009)**
  Given "Visa" limit 2,000,000.00 with end-of-day debts 200,000.00, 600,000.00 and 400,000.00 over a 3-day period
  When the card is shown
  Then Visa's average is 20% and maximum 30%
- **AC-STA-016-02 — The limit in force each day (BR-STA-009, DEC-164)**
  Given "Visa" with a limit of 1,000,000.00 recorded before the period, raised to 2,000,000.00 during its second day, and an end-of-day debt of 500,000.00 on each of 3 days
  When the card is shown
  Then the daily utilizations are 50%, 25% and 25%: the average is 33.33% and the maximum 50%
- **AC-STA-016-03 — Before the first record (BR-STA-009, DEC-164)**
  Given "Visa" with a current limit of 2,000,000.00 and no limit change recorded before the period
  When a day of the period before the first record is computed
  Then that day uses 2,000,000.00
- **AC-STA-016-04 — Each card against its own limit (BR-STA-009, DEC-231)**
  Given "Visa" owing 100,000.00 of a limit of 2,000,000.00 and "Master" owing nothing of the same limit
  When the user looks at the use of their cards
  Then "Visa" is filled to 5% and "Master" is empty, each with what is owed of its limit and its average and highest use of the period

**Edge cases**
- A limit change mid-period uses each day's limit; a change made offline counts from the time the user made it, not from its upload.

**Traceability:** FR-STA-016 · BR-STA-009 · DEC-164, DEC-231 · SRC L213

### FR-STA-017 — Debt-to-income ratio

**Description:** Share of income going to recurring debt payments.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system computes recurring debt payments (BR-STA-007) and income (gross where recorded) and the ratio (BR-STA-006).

**Alternative and error flows**
- **A1 — No income** (BR-STA-006): the card shows "No income yet" ("Sin ingresos aún") instead of a percentage (DEC-154).

**Postconditions**
- The card states whether gross or net income was used.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | the last complete month by the month start day, else the current month; not chosen by the user | — | BR-STA-006, DEC-154 |

**Acceptance criteria**

- **AC-STA-017-01 — Ratio with gross income (BR-STA-006, BR-STA-007)**
  Given data set S1
  When the card is shown for this month
  Then recurring debt payments are 1,312,487.89 (Visa 424,000.00 + Car loan 888,487.89), income 7,000,000.00 (gross salary 6,000,000.00 + sale 1,000,000.00) and the ratio 18.75%, stating that gross income was used where recorded
- **AC-STA-017-02 — No income (BR-STA-006)**
  Given a period without income
  When the card is shown
  Then the ratio is not available

**Edge cases**
- None.

**Traceability:** FR-STA-017 · BR-STA-006, BR-STA-007 · DEC-026 · SRC L214

### FR-STA-018 — Recurring debt payments

**Description:** The main recurring debt payments of the period.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system lists the payments of BR-STA-007 grouped by account or planned payment, largest first.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | BR-STA-007 |

**Acceptance criteria**

- **AC-STA-018-01 — Listed (BR-STA-007)**
  Given data set S1
  When the card is shown
  Then it lists Car loan 888,487.89 and Visa 424,000.00, in that order

**Edge cases**
- A one-time planned payment in "Loans, interest" is not recurring and is not listed.

**Traceability:** FR-STA-018 · BR-STA-007 · SRC L215

### FR-STA-019 — Money flow table

**Description:** Count, average per day, average per transaction and total, for income and expenses.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system computes BR-STA-010 for the period.

**Alternative and error flows**
- **A1 — No transactions** (BR-STA-010): averages not available.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | BR-STA-010 |

**Acceptance criteria**

- **AC-STA-019-01 — Table (BR-STA-010)**
  Given data set S1
  When the table for this month is shown
  Then income: count 2, average per day 193,548.39, average per transaction 3,000,000.00, total 6,000,000.00; expenses: count 5, average per day 91,096.77, average per transaction 564,800.00, total 2,824,000.00
- **AC-STA-019-02 — Days gone by (BR-STA-010)**
  Given today 2026-03-10 and expenses of 100,000.00 on 03-02 and 200,000.00 on 03-09
  When the table for this month is shown
  Then the average per day of the expenses is 30,000.00; once March ends, it is 9,677.42

**Edge cases**
- None.

**Traceability:** FR-STA-019 · BR-STA-010 · DEC-321 · SRC L217-219

### FR-STA-020 — Income and expense ledger

**Description:** Income by category and expenses by main category, in local currency.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The system totals income by category and expenses by top-level category for the period (BR-STA-002, BR-STA-003).

**Alternative and error flows**
- None.

**Postconditions**
- There is no "unknown income" line.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | this month | — |

**Acceptance criteria**

- **AC-STA-020-01 — Ledger (BR-STA-002, BR-STA-003)**
  Given data set S1
  When the ledger for this month is shown
  Then income 6,000,000.00 (Salary, invoices 5,000,000.00; Sale 1,000,000.00) and expenses 2,824,000.00 (Housing 1,500,000.00; Food & drinks 1,200,000.00; Communication, PC 100,000.00; Financial expenses 24,000.00)

**Edge cases**
- None.

**Traceability:** FR-STA-020 · BR-STA-002, BR-STA-003 · DEC-043 · SRC L220-225

### FR-STA-021 — Assets (net worth)

**Description:** Assets minus liabilities, trend, split by account type and liquidity.

**Actor:** system · **Trigger:** opening the assets section

**Preconditions**
- None.

**Main flow**
1. The system classifies balances and debts (BR-STA-015) at the latest rate; past points of the trend use each account and debt as it stood that day, at that day's rate (BR-CUR-006, DEC-165).
2. It shows net worth, its trend over the period, assets by account type, and liquidity = (cash + checking + savings + general) ÷ assets.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | 1 year | BR-STA-015 |

**Acceptance criteria**

- **AC-STA-021-01 — Net worth (BR-STA-015)**
  Given data set S1
  When the assets section is shown
  Then assets are 11,500,000.00 (accounts 11,200,000.00 + receivable from Luis 300,000.00), liabilities 8,900,000.00 and net worth 2,600,000.00
- **AC-STA-021-02 — Liquidity (BR-STA-015)**
  Given data set S1
  When liquidity is shown
  Then it is 97.39%
- **AC-STA-021-03 — Debts as they stood on each day (BR-STA-015, DEC-165)**
  Given Ana lent Luis 300,000.00 on March 1, Luis repaid 100,000.00 on March 10, and Ana lent Eva 50,000.00 as a linked debt on March 12, whose adjustment of +20,000.00 was accepted on March 20
  When the net worth trend shows the ends of March 5, March 15 and March 25
  Then the receivables counted are 300,000.00; 250,000.00 (200,000.00 + 50,000.00); and 270,000.00
- **AC-STA-021-04 — A debt in another currency, at that day's rate (BR-STA-015, BR-CUR-006, DEC-165)**
  Given a lent debt of 100.00 USD outstanding the whole month, with rates of 4,000 on March 5 and 4,200 on March 25
  When the trend shows those two days
  Then the debt counts 400,000.00 and 420,000.00; on a day without a rate it is left out
- **AC-STA-021-05 — A general account is money to use now (BR-STA-014, DEC-310)**
  Given a savings account with 100,000.00, of which 40,000.00 are in a pocket, a general account with 200,000.00, a bonus account with 50,000.00 and an investment account with 650,000.00
  When liquidity is shown
  Then it is 30%, of a liquid balance of 300,000.00
- **AC-STA-021-06 — A card in favor of the user (BR-STA-015)**
  Given a savings account with 500,000.00 and a credit card with 100,000.00 in favor of the user
  When the assets section is shown
  Then assets are 600,000.00, of which the card has 100,000.00, liabilities 0.00 and net worth 600,000.00, what the balances by account add up to

**Edge cases**
- Borrowed debts with a person are liabilities; borrowing tracked inside a loan account is counted once, through the account.
- A debt created after a point counts 0 at that point.

**Traceability:** FR-STA-021 · BR-STA-015 · DEC-016, DEC-052, DEC-165, DEC-310, DEC-320 · SRC L195

### FR-STA-022 — Gauge values

**Description:** Seven gauges with three bands each.

**Actor:** system · **Trigger:** home or statistics shown; inputs change

**Preconditions**
- None.

**Main flow**
1. The system computes each gauge's value and band with BR-STA-014.

**Alternative and error flows**
- **A1 — No data** (BR-STA-014): the gauge shows not available.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-STA-014 |

**Acceptance criteria**

- **AC-STA-022-01 — Balance gauge (BR-STA-014)**
  Given data set S1
  When gauges are computed
  Then balance is 4.0 months (11,200,000.00 ÷ 2,800,000.00), band good
- **AC-STA-022-02 — Cash flow gauge (BR-STA-014)**
  Given data set S1
  When gauges are computed
  Then cash flow is 52.9%, band good
- **AC-STA-022-03 — Expenses gauge (BR-STA-014)**
  Given data set S1 (whole month elapsed)
  When gauges are computed
  Then expenses are 100.9% of the usual pace, band medium
- **AC-STA-022-04 — Credit and payables gauges (BR-STA-014)**
  Given data set S1
  When gauges are computed
  Then credit is 18% (good) and payables 18.75% (good)
- **AC-STA-022-05 — Receivables gauge (BR-STA-014)**
  Given data set S1, where the loan to Luis is overdue
  When gauges are computed
  Then receivables is 100% overdue, band low
- **AC-STA-022-06 — Not available (BR-STA-014)**
  Given a user with no lent debts
  When gauges are computed
  Then the receivables gauge is not available
- **AC-STA-022-07 — Payables look at the last complete month (BR-STA-006, DEC-154)**
  Given today 2026-03-10, month start day 1, history since January, payments of 10,000.00 due in February and 20,000.00 in March, and February income 40,000.00 net with 50,000.00 gross
  When gauges are computed
  Then payables use February: 10,000.00 ÷ 50,000.00 = 20%; with month start day 15 the month is 15 January to 14 February
- **AC-STA-022-08 — No complete month yet (DEC-154)**
  Given history since 2026-03-01 and today 2026-03-10
  When gauges are computed
  Then payables use March
- **AC-STA-022-09 — No income yet (DEC-154)**
  Given no income in the month used
  When gauges are computed
  Then payables show "No income yet" ("Sin ingresos aún") instead of a percentage
- **AC-STA-022-10 — Outlook gauge (BR-STA-014)**
  Given a liquid balance of 1,000,000.00, planned payments of 800,000.00 in the next 30 days, 200,000.00 of them overdue, planned income of 500,000.00, and other expenses of 700,000.00 and other income of 300,000.00 a month
  When gauges are computed
  Then the outlook is 1.2 (1,800,000.00 ÷ 1,500,000.00), band good; without a complete month of history, 1.88 (1,500,000.00 ÷ 800,000.00)

**Edge cases**
- Values exactly on a limit fall in the higher band for "≥" limits, as written in BR-STA-014.

**Traceability:** FR-STA-022 · BR-STA-005, BR-STA-014 · DEC-012, DEC-032, DEC-053, DEC-320 · SRC L123

### FR-STA-023 — Statistics period

**Description:** Each card's period can be chosen and is kept.

**Actor:** user · **Trigger:** choosing a period

**Preconditions**
- None.

**Main flow**
1. The user picks a period from the card's options (BR-STA-004); the card recomputes and the choice is kept for that card.

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| period | enum | yes | BR-STA-004 | per card | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-023-01 — Outlook options (BR-STA-004)**
  Given an outlook card
  When the user chooses the period
  Then next 7 days, next 30 days, rest of this month and next month are offered
- **AC-STA-023-02 — Kept per card (BR-STA-004)**
  Given the cash flow card set to "6 months"
  When the user leaves and returns to statistics
  Then it is still "6 months"

**Edge cases**
- "Next 7 days" and "next 30 days" include today (DEC-073).

**Assumptions**
- Options and keeping the choice (BR-STA-004) are team proposals.

**Traceability:** FR-STA-023 · BR-STA-004 · SRC L195

### FR-STA-024 — Where the income comes from

**Description:** The income of the period by source: by category, by payer or by tag.

**Actor:** system · **Trigger:** opening the card

**Preconditions**
- None.

**Main flow**
1. The user picks categories, payers or tags.
2. The system groups the income of the period (BR-STA-001, BR-STA-002, BR-STA-003) by the category chosen in each one, by its payer or by its tags, and shows each source with its amount, largest first, and the total.

**Alternative and error flows**
- **A1 — No income in the period**: the card says that recording an income with its category shows its source here.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| view | enum | yes | categories, payers, tags | categories | — |
| period | enum | yes | BR-STA-004 | this month | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-024-01 — By category (BR-STA-001, BR-STA-002)**
  Given data set S1
  When the categories view of this month is shown
  Then it is Salary, invoices 5,000,000.00 and Sale 1,000,000.00, in that order, with a total of 6,000,000.00
- **AC-STA-024-02 — In the user's own words (DEC-232, BR-STA-003)**
  Given data set S1, an income of 200,000.00 and another of 100.00 USD at 4,000.00, both in "Logo design", a category the user created, and one of 10,000.00 without category
  When the categories view is shown
  Then "Logo design" is a source of 600,000.00, and the income without category goes last with 10,000.00
- **AC-STA-024-03 — By payer and by tag**
  Given data set S1, with the salary paid by Acme and tagged Fixed
  When the payers and the tags views are shown
  Then Acme is 5,000,000.00 and income without payer 1,000,000.00; Fixed is 5,000,000.00 and untagged income 1,000,000.00
- **AC-STA-024-04 — What is not income (BR-STA-002)**
  Given a transfer between accounts, a loan received from Ana, an income of February and an expense
  When the card of March is shown
  Then none of them is a source
- **AC-STA-024-05 — The month that ended (BR-HOM-002)**
  Given data set S1 and today 2026-04-01
  When the period is this month and then last month
  Then there is no income first, and 6,000,000.00 then
- **AC-STA-024-06 — Without income (A1)**
  Given a period without income
  When the card is shown
  Then it says how to see where the income comes from

**Edge cases**
- An income with two tags counts in both; the total of the tags view can exceed the income of the period.

**Traceability:** FR-STA-024 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004 · DEC-233

### FR-STA-025 — Detailed cash flow

**Description:** The period as a company reports its cash flow: start, activities and end of the everyday money.

**Actor:** user · **Trigger:** activating the detailed cash flow on the cash flow card

**Preconditions**
- None.

**Main flow**
1. The user activates the detailed cash flow.
2. The system shows the everyday money at the start of the period, what each activity added or took with its lines, and the everyday money at the end (BR-STA-016), in local currency.
3. The choice stays on the device until the user goes back to the simple cash flow.

**Alternative and error flows**
- **A1 — An activity without transactions**: it is shown with 0.00 and no lines.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| view | enum | yes | simple, detailed | simple | — |
| period | enum | yes | BR-STA-004 | this month | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-025-01 — March as a company would report it (BR-STA-016)**
  Given data set S1, with the restaurant paid with the Visa, everything else from everyday accounts, and 1 USD = 3,900.00 on 2026-02-28
  When the detailed cash flow of this month is shown
  Then the start is 8,274,000.00; operating 3,576,000.00 (income 6,000,000.00, expenses 2,424,000.00, by category); investing −300,000.00 (lent to Luis); financing −400,000.00 (paid to the Visa); change in the value of other currencies 50,000.00; end 11,200,000.00
- **AC-STA-025-02 — Bought with credit (BR-STA-016)**
  Given the same data
  When the detailed cash flow is shown
  Then it says that 400,000.00 were bought with credit, which with the 2,424,000.00 are the expenses of the simple cash flow; without purchases of that kind it says nothing
- **AC-STA-025-03 — Everything adds up (BR-STA-016)**
  Given an account created in the period with 30,000.00, 40,000.00 spent by another member of a joint account, and transfers to and from an investment account and an account excluded from statistics
  When the detailed cash flow is shown
  Then the first two have their own line, the transfers are investing activities, and the start plus every line is the end
- **AC-STA-025-04 — Activated and kept**
  Given the simple cash flow, the one shown until the user chooses
  When the user activates the detailed one, leaves and returns
  Then the detailed one is shown until they go back to the simple one, in the statistics and on the home alike (DEC-249)
- **AC-STA-025-05 — Hidden amounts (BR-SET-002)**
  Given hidden amounts
  When the detailed cash flow is shown
  Then its lines are there and no amount can be read
- **AC-STA-025-06 — A period already over**
  Given today 2026-04-02 and an expense of that day
  When the detailed cash flow of last month and of this month are shown
  Then the first one ends on 2026-03-31 without that expense, and the second starts with that same amount and ends today
- **AC-STA-025-07 — Currencies (BR-STA-016)**
  Given 400,000.00 COP transferred to an account in USD as 95.00 USD at 4,000.00, and an account in EUR without a rate
  When the detailed cash flow is shown
  Then there is no activity, the change in the value of other currencies is −20,000.00, and the account in EUR is not counted at the start nor at the end

**Edge cases**
- An income or an expense recorded in an investment or insurance account moves no everyday money.
- A deleted transaction is in no line and in no balance.

**Traceability:** FR-STA-025 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-016 · DEC-234

### FR-STA-026 — Small expenses

**Description:** What the small everyday expenses of the period add up to, and where they go.

**Actor:** system, user · **Trigger:** opening the card; choosing the limit

**Preconditions**
- None.

**Main flow**
1. The system takes the limit chosen by the user or, without one, the suggested limit (BR-STA-017).
2. The system shows the total of the small expenses of the period, how many they are, their part of everything spent in percent with one decimal, how much of them went to categories of nature want, and what they would come to in a year at the same pace (BR-STA-017).
3. The system shows the amount and the number of small expenses of each category chosen in them, largest first.
4. The user can choose another limit, starting from the one in force; the system keeps it on every device of the user and computes the card again.

**Alternative and error flows**
- **A1 — The suggested limit again**: with a limit of their own, the user can go back to the suggested one.
- **A2 — No small expenses in the period**: the card says so, with the limit.
- **A3 — No expense recorded yet**: there is no limit to suggest; the card says what it will show.
- **E1 — Limit outside its bounds**: rejected (BR-STA-017).

**Postconditions**
- The chosen limit is kept with its currency.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| limit | amount | no | 0.01 to 999,999,999.99, in local currency | suggested limit | BR-STA-017 |
| period | enum | yes | BR-STA-004 | this month | BR-STA-004 |

**Acceptance criteria**

- **AC-STA-026-01 — What they add up to**
  Given today 2026-03-31, 20 expenses of 3,500.00 in Public transport (need), 10 of 4,000.00 in Bar, cafe (want) and one of 290,000.00 in Groceries, all of March, and a limit of 5,000.00
  When the card of this month is shown
  Then the small expenses are 110,000.00 in 30 expenses, 27.5% of everything spent, 40,000.00 of them in want; in a year they would come to 1,295,161.29; Public transport has 70,000.00 in 20 and Bar, cafe 40,000.00 in 10, in that order
- **AC-STA-026-02 — What counts (BR-STA-017)**
  Given a limit of 5,000.00, an expense of 5,000.00, another of 1.25 USD at 4,000.00, one of 4,000.00 with a credit card, one of 5,000.01, and, below the limit, a confirmed planned payment, the interest of an installment, a debt, a transfer that pays the card, an income, a deleted expense, one of an account excluded from statistics and one of February
  When the card of March is shown
  Then only the first three are small expenses
- **AC-STA-026-03 — Suggested limit (BR-STA-017)**
  Given expenses recorded by hand of 2,500.00, 3,500.00, 3,500.00, 45,000.00 and 120,000.00 in the last 90 days, and no chosen limit
  When the limit is suggested
  Then it is 5,000.00; with a single expense of 12,700.00 it is 20,000.00; expenses of 91 days ago or more count only when there are no later ones
- **AC-STA-026-04 — Chosen limit (BR-STA-017)**
  Given a suggested limit of 5,000.00
  When the user chooses 80,000.00
  Then the card uses it, on every device of the user; 0 and 1,000,000,000.00 are rejected; after changing the local currency the suggested limit is used; and going back to the suggested limit forgets the chosen one
- **AC-STA-026-05 — A year at this pace (BR-STA-017)**
  Given one small expense of 7,000.00 on 2026-03-01
  When the card of this month is shown on 2026-03-06 and on 2026-03-07
  Then there is no yearly figure the first day, and it is 365,000.00 the second; for a user whose first transaction is of 2026-03-22, on 2026-03-31 it counts 10 days
- **AC-STA-026-06 — Without small expenses (A2, A3)**
  Given a period without small expenses, and a user without any expense
  When the card is shown
  Then the first one is told that there are none up to the limit, and the second what the card will show
- **AC-STA-026-07 — Hidden amounts (BR-SET-002)**
  Given hidden amounts
  When the card is shown
  Then its categories and how many expenses each has are there, and no amount can be read, the limit included

**Edge cases**
- An expense without category counts as "without category".
- An expense in a subcategory counts under the subcategory, the most specific one chosen.

**Traceability:** FR-STA-026 · BR-STA-001, BR-STA-002, BR-STA-003, BR-STA-004, BR-STA-017 · DEC-236, DEC-237

### FR-STA-027 — Advice from the user's behavior

**Description:** What the user's own figures suggest changing or keeping, and why.

**Actor:** system, user · **Trigger:** opening the home or the advice; recording borrowed money

**Preconditions**
- None.

**Main flow**
1. The system computes on the device which advice applies (BR-STA-018) and presents it in order, each with its reason, its figures and the way to act on it.
2. The user follows one, or hides it for 30 days.

**Alternative and error flows**
- **A1 — Nothing applies**: the system says that there is nothing to correct or, in the first 30 days, when there will be advice.
- **A2 — Hidden advice**: the user can bring back all of it at once.
- **A3 — About to borrow**: the system warns when BR-STA-018 says so; the user can go on.

**Postconditions**
- Hiding changes only this device.

**Acceptance criteria**

- **AC-STA-027-01 — Borrowing without enough money**
  Given 90 days with expenses of 2,700,000.00, income of 2,400,000.00 and 200,000.00 borrowed
  When the advice is shown
  Then the first piece says that the user borrows to cover their expenses, with the three figures; without the borrowed money, that they spend 300,000.00 more than they earn; without income recorded, it asks to record it; with 29 days, nothing; and choosing to borrow warns and lets the user go on
- **AC-STA-027-02 — Payments that are not covered**
  Given a liquid balance of 1,800,000.00, planned income of 50,000.00 and pending payments of 2,000,000.00 up to 30 days from today, one of them overdue
  When the advice is shown
  Then 150,000.00 are missing
- **AC-STA-027-03 — Debts and cards**
  Given a debt-to-income ratio of 43.1% and a credit utilization of 55%
  When the advice is shown
  Then there is one piece for each; with exactly 43% and 50% there is none
- **AC-STA-027-04 — Budgets**
  Given monthly budgets of 1,000.00 with 1,200.00, 1,500.00 and 600.00 spent on day 11 of 31
  When the advice is shown
  Then the second one is exceeded by 500.00, and the third has 400.00 left for 20 days, 20.00 a day
- **AC-STA-027-05 — No cushion**
  Given average monthly expenses of 900,000.00
  When the liquid balance is 300,000.00
  Then it covers 10 days; with 900,000.00 there is no advice
- **AC-STA-027-06 — Wants and small expenses**
  Given an income of 3,000,000.00, of which 10% was kept
  When more than 900,000.00 went to categories of nature want, or small expenses were 10% of what was spent in the last 30 days
  Then there is a piece of advice for each
- **AC-STA-027-07 — Saving well**
  Given 20% of the income kept
  When the advice is shown
  Then it says so and does not mention wants nor small expenses; with a debt-to-income ratio of 60% only the debts are mentioned
- **AC-STA-027-08 — Order, reasons and ways**
  Given several pieces that apply
  When they are shown
  Then they follow the order of BR-STA-018, each with its figures and leading to where something can be done; the home shows the first one and how many there are
- **AC-STA-027-09 — Hidden**
  Given a piece hidden on 2026-04-15
  When the advice is shown on 2026-05-14 and on 2026-05-15
  Then it is absent the first day and back the second; bringing the hidden ones back shows it at once
- **AC-STA-027-10 — Hidden amounts (BR-SET-002)**
  Given hidden amounts
  When the advice is shown
  Then no amount can be read
- **AC-STA-027-11 — What the credit cards ask for (BR-STA-018)**
  Given today 2026-01-15, a liquid balance of 500,000.00 and a credit card with cut-off day 25 and payment day 10, with a purchase of 600,000.00 without installments made on 01-10
  When the advice is shown
  Then payments of 600,000.00 are not covered, the card asks for all of it, and 100,000.00 are missing; a planned transfer that pays the card changes nothing, a purchase in 3 installments adds only the first one, a planned expense of 20,000.00 charged to the card on 01-20 adds up, and one of 02-05, which the card asks for in March, does not

**Edge cases**
- A budget in another currency shows its own currency.

**Traceability:** FR-STA-027 · BR-STA-006, BR-STA-008, BR-STA-014, BR-STA-017, BR-STA-018, BR-BUD-006 · DEC-053, DEC-238, DEC-320
