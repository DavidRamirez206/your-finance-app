# ACC — Accounts

> Requirements catalog for the accounts domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Accounts and their lifecycle, balances and the rules that protect them, balance alerts, exclusion from
statistics, credit card, loan and mortgage data, and the interest and installment engine. Transactions
that move balances are in TRX; currencies in CUR.

## Functional requirements

### FR-ACC-001 — Create an account

- **Statement:** The user can create an account with a name, a description, an initial balance, a currency, a color and an account type, and optionally configure balance alerts and exclusion from statistics. The system asks for confirmation before creating it.
- **Source:** SRC L22-60
- **Status:** confirmed
- **Rules:** BR-ACC-001, BR-ACC-002, BR-ACC-003, BR-XCT-010
- **Screen notes:** UI-ACC-002
- **Depends on:** FR-CUR-002, FR-XCT-001

### FR-ACC-002 — Account types

- **Statement:** Every account has one type: general, cash, checking, credit card, savings, bonus, insurance, investment, loan or mortgage. A new account can be general, cash, checking, savings or credit card; the other types stay on the accounts that have them. The system shall say what each type is for. A debit card is not a type of account (FR-ACC-022).
- **Source:** SRC L47; DEC-172, DEC-235, DEC-310
- **Status:** confirmed
- **Rules:** BR-TRX-003

### FR-ACC-003 — Account color

- **Statement:** The user can give an account a color from a default palette or any custom color, including by hexadecimal code or by its red, green and blue values.
- **Source:** SRC L36-45; DEC-066, DEC-067, DEC-068, DEC-276
- **Status:** confirmed
- **Rules:** BR-XCT-016
- **Screen notes:** UI-ACC-003, UI-SET-005
- **Notes:** The client did not define the default palette (SRC L36); the team proposes one per theme in UI-SET-005.

### FR-ACC-004 — Minimum balance alert

- **Statement:** The user can turn on a minimum balance alert for an account that is neither a loan nor a mortgage and set its threshold; the user is notified when the balance, or the available credit of a credit card, reaches or falls below it.
- **Source:** SRC L50-52; DEC-004, DEC-045, DEC-293
- **Status:** confirmed
- **Rules:** BR-ACC-006
- **Depends on:** FR-NOT-003

### FR-ACC-005 — Maximum balance alert

- **Statement:** The user can turn on a maximum balance alert for an account that is not a credit card, a loan or a mortgage and set its threshold; the user is notified when the balance reaches or exceeds it.
- **Source:** SRC L53; DEC-004, DEC-293
- **Status:** confirmed
- **Rules:** BR-ACC-007
- **Depends on:** FR-NOT-003

### FR-ACC-006 — Exclude an account from statistics

- **Statement:** The user can exclude an account from statistics.
- **Source:** SRC L55-56; DEC-035
- **Status:** confirmed
- **Rules:** BR-STA-001, BR-STA-002

### FR-ACC-007 — List and search accounts

- **Statement:** The user can see all accounts, each with its balance and how much of it is in its pockets, and search them by name, with results updating while typing.
- **Source:** SRC L13, L185, L278; DEC-321
- **Status:** confirmed
- **Rules:** BR-XCT-012, BR-ACC-032
- **Screen notes:** UI-ACC-004

### FR-ACC-008 — Account detail

- **Statement:** The user can see an account's name, type and balance, a chart of its balance over the last 30 days, its 5 most recent transactions, and access the transaction history already filtered by that account.
- **Source:** SRC L18-20
- **Status:** confirmed
- **Rules:** BR-ACC-017, BR-TRX-016
- **Screen notes:** UI-ACC-001
- **Depends on:** FR-TRX-013, FR-TRX-020

### FR-ACC-009 — Edit an account

- **Statement:** The user can edit an account's name, description, color, balance alerts, exclusion from statistics and, where applicable, its credit card, loan or mortgage data, after confirming.
- **Source:** SRC L278
- **Status:** confirmed
- **Rules:** BR-ACC-001, BR-ACC-002, BR-ACC-008, BR-ACC-015, BR-XCT-010

### FR-ACC-010 — Delete an account

- **Statement:** The user can delete an account that nothing references, after confirming.
- **Source:** SRC L278; DEC-020
- **Status:** confirmed
- **Rules:** BR-ACC-009, BR-XCT-010

### FR-ACC-011 — Credit card data

- **Statement:** A credit card account also records its credit limit, interest rate and rate type and, when it is another one, the rate of its cash advances. The user is told to check the rate and rate type with their bank if unsure.
- **Source:** SRC L192, L212; DEC-018, DEC-033, DEC-044, DEC-173, DEC-230
- **Status:** confirmed
- **Rules:** BR-ACC-010, BR-ACC-012
- **Depends on:** FR-XCT-008

### FR-ACC-012 — Loan and mortgage data

- **Statement:** A loan or mortgage account also records its interest rate, rate type and term in months.
- **Source:** DEC-046
- **Status:** confirmed
- **Rules:** BR-ACC-011, BR-ACC-012

### FR-ACC-013 — Overall balance

- **Statement:** The system shall compute the overall balance as the sum of all account balances, in local currency.
- **Source:** SRC L130
- **Status:** confirmed
- **Rules:** BR-STA-001
- **Depends on:** FR-CUR-006
- **Notes:** Balances are converted with BR-CUR-006 (DEC-047).

### FR-ACC-014 — Installment plan for credit card purchases and cash advances

- **Statement:** For each credit card expense or cash advance with more than one installment, the system shall calculate the installment plan (principal and interest per installment) and create one planned payment per installment.
- **Source:** SRC L192; DEC-044, DEC-046, DEC-295
- **Status:** confirmed
- **Rules:** BR-ACC-012, BR-ACC-013, BR-ACC-015, BR-ACC-016, BR-ACC-037
- **Depends on:** FR-TRX-028, FR-TRX-029, FR-PLN-005

### FR-ACC-015 — Installment plan for loans and mortgages

- **Statement:** For a loan or mortgage account with an outstanding debt, the system shall calculate a fixed-installment plan from its rate, rate type and term, and create one planned payment per installment.
- **Source:** DEC-046
- **Status:** confirmed
- **Rules:** BR-ACC-012, BR-ACC-014, BR-ACC-016
- **Depends on:** FR-PLN-005
- **Notes:** The plan is generated when the account is created with a debt or when money is borrowed into it (FR-DBT-003).

### FR-ACC-016 — Share an account as a joint account

- **Statement:** The owner of an account that is not a debt account can share it as a joint account by inviting friends, after being warned that members will see its whole history.
- **Source:** DEC-104, DEC-107
- **Status:** confirmed
- **Rules:** BR-ACC-018, BR-ACC-025, BR-SHR-001 to BR-SHR-003

### FR-ACC-017 — Record transactions in a joint account

- **Statement:** A member of a joint account can record in it incomes, expenses, transfers in from their own accounts and transfers out; each one is saved only when the server confirms it, and each outflow is added to its activity (FR-SHR-007) and notified to the other members.
- **Source:** DEC-104, DEC-105, DEC-117, DEC-121
- **Status:** confirmed
- **Rules:** BR-ACC-019, BR-ACC-020, BR-ACC-021

### FR-ACC-018 — Edit or delete a joint account transaction

- **Statement:** The author of a transaction of a joint account can edit or delete it, under the latest-transaction rule.
- **Source:** DEC-104, DEC-117
- **Status:** confirmed
- **Rules:** BR-ACC-019, BR-ACC-020, BR-ACC-021, BR-TRX-009

### FR-ACC-019 — A joint account in each member's views

- **Statement:** The system shall show a joint account in every member's account list and count its balance in every member's total balance.
- **Source:** DEC-104
- **Status:** confirmed
- **Rules:** BR-ACC-023

### FR-ACC-020 — Balance alerts of a joint account

- **Statement:** Each member of a joint account can set their own minimum and maximum balance alerts for it.
- **Source:** DEC-104
- **Status:** confirmed
- **Rules:** BR-ACC-006, BR-ACC-007

### FR-ACC-021 — Manage a joint account

- **Statement:** The owner of a joint account can edit it, remove members and delete it while nothing references it (BR-ACC-009), after confirming; deleting tells every member. Any member, the owner included, can leave it.
- **Source:** DEC-104, DEC-123
- **Status:** confirmed
- **Rules:** BR-SHR-001, BR-SHR-004, BR-ACC-009

### FR-ACC-022 — Cards

- **Statement:** The user can register debit cards, each with its name and the savings, checking or general account it spends from, change both and delete the card, after confirming. The user can say from which savings, checking or general account each of their credit cards is paid, or from none. Each account shows its debit cards and the credit cards paid from it.
- **Source:** SRC L117; DEC-235, DEC-247, DEC-310
- **Status:** confirmed
- **Rules:** BR-ACC-027, BR-TRX-028, BR-XCT-010
- **Screen notes:** UI-ACC-002, UI-ACC-004, UI-ACC-005, UI-TRX-004

### FR-ACC-023 — What a credit card owes and its payment

- **Statement:** The user can see what each of their credit cards owes, separating what is paid by installments from the rest, and pay it from another account with the amount and the account already proposed (FR-ACC-042). Paying a card is a transfer: it is never an expense, because what was bought with the card already is; only its interest is.
- **Source:** SRC L192-193; DEC-236, DEC-301
- **Status:** confirmed
- **Rules:** BR-ACC-016, BR-ACC-028, BR-STA-002, BR-TRX-003
- **Depends on:** FR-TRX-003, FR-PLN-005
- **Screen notes:** UI-ACC-001, UI-TRX-004

### FR-ACC-024 — Paying installments ahead

- **Statement:** The user can pay ahead part or all of the pending installments of a credit card purchase, a loan, a mortgage or a bank loan, choosing whether fewer installments are left or each one is lower, after seeing how many are left, the next one and the interest saved with each choice.
- **Source:** DEC-241
- **Status:** confirmed
- **Rules:** BR-ACC-029, BR-ACC-004, BR-ACC-016, BR-DBT-015, BR-STA-002
- **Depends on:** FR-PLN-005
- **Screen notes:** UI-PLN-003

### FR-ACC-025 — Handling fee of a card

- **Statement:** The user can say that a debit or credit card has a handling fee, when creating it or later, with its amount, the date of its first payment and how often it is charged, change it and remove it, after confirming.
- **Source:** DEC-248
- **Status:** confirmed
- **Rules:** BR-ACC-030, BR-PLN-002, BR-XCT-010
- **Depends on:** FR-ACC-022, FR-PLN-001
- **Screen notes:** UI-ACC-002, UI-ACC-005

### FR-ACC-026 — Paying what is owed of a handling fee

- **Statement:** The user can see how many charges of the handling fee of a card are owed and how much they add up to, and pay them together after confirming. The system shall never pay one by itself.
- **Source:** DEC-248
- **Status:** confirmed
- **Rules:** BR-ACC-031, BR-ACC-004, BR-PLN-010
- **Depends on:** FR-ACC-025, FR-PLN-005
- **Screen notes:** UI-ACC-005

### FR-ACC-027 — Pockets of an account

- **Statement:** The user can create and rename pockets inside an account, and delete the empty ones, each with a name, a color, which can be that of the account, and an icon, after confirming, and see what each one holds and what is left available.
- **Source:** DEC-253, DEC-279, DEC-326
- **Status:** confirmed
- **Rules:** BR-ACC-032, BR-XCT-010
- **Screen notes:** UI-ACC-006

### FR-ACC-028 — Put money in a pocket and take it out

- **Statement:** The user can put available money of the account in a pocket and take it out, after confirming, and see each time it was done with its date and amount.
- **Source:** DEC-253
- **Status:** confirmed
- **Rules:** BR-ACC-032, BR-TRX-001
- **Depends on:** FR-ACC-027
- **Screen notes:** UI-ACC-006

### FR-ACC-029 — Adjust the balance

- **Statement:** The user can write what an account really holds, or what is really owed in one of debt, and the system shall propose the transaction that is missing, for the difference, which the user completes and records like any other.
- **Source:** DEC-259
- **Status:** confirmed
- **Rules:** BR-ACC-033, BR-TRX-003, BR-ACC-004

### FR-ACC-030 — Statement of a credit card

- **Statement:** The user can give a credit card the day of the month its statement is cut and the day it is paid, and see what the last statement still asks for, until when, and when the next one is cut.
- **Source:** DEC-268
- **Status:** confirmed
- **Rules:** BR-ACC-034, BR-ACC-028
- **Depends on:** FR-ACC-001, FR-ACC-023

### FR-ACC-031 — Part of each income to a pocket

- **Statement:** The user can choose, for each pocket, the percentage of every new income of its account that goes to it, or none. The system shall put it in when the income is recorded.
- **Source:** DEC-278
- **Status:** confirmed
- **Rules:** BR-ACC-035, BR-ACC-032
- **Screen notes:** UI-ACC-006
- **Depends on:** FR-ACC-027, FR-TRX-001

### FR-ACC-032 — Disable and enable an account

- **Statement:** The user can disable an account they no longer use, keeping its history, and enable it again.
- **Source:** DEC-177, DEC-194, DEC-195
- **Status:** confirmed
- **Rules:** BR-ACC-036
- **Depends on:** FR-ACC-001

### FR-ACC-033 — How a credit card charges

- **Statement:** The user can say how a credit card charges what is paid in installments: the same every month or less each month, whether the first payment of a purchase has interest, how many installments the bank sets for cash advances, for purchases in another currency and for the other purchases, and whether a purchase in one installment has interest. They can say it in the card or, for the number of installments and the interest of one, while recording a movement.
- **Source:** DEC-295
- **Status:** confirmed
- **Rules:** BR-ACC-037, BR-ACC-013
- **Depends on:** FR-ACC-011, FR-ACC-014
- **Screen notes:** UI-ACC-007, UI-TRX-004
- **Notes:** The system does not ask for it when the card is created. It proposes it when the bank asks for an amount that shows it (FR-ACC-044).

### FR-ACC-034 — Installments recorded before saying how the card charges

- **Statement:** When a credit card has pending installments that go down and the user never said how it charges, the system shall ask whether the bank charges the same every month, and calculate the pending ones again when it does.
- **Source:** DEC-295
- **Status:** confirmed
- **Rules:** BR-ACC-037
- **Depends on:** FR-ACC-033
- **Screen notes:** UI-ACC-007

### FR-ACC-035 — What the debt of a credit card costs

- **Statement:** The user can see, for each of their credit cards, the minimum payment and until when it is paid, what the payment after it will be, what is owed, the interest expected to be paid, the interest already paid, the interest saved by paying ahead, and what is left to pay in total.
- **Source:** DEC-296, DEC-304
- **Status:** confirmed
- **Rules:** BR-ACC-038, BR-ACC-039, BR-ACC-047, BR-ACC-028
- **Depends on:** FR-ACC-023, FR-ACC-030
- **Screen notes:** UI-ACC-008

### FR-ACC-036 — What each purchase and cash advance costs

- **Statement:** The user can see the figures of FR-ACC-035 for each purchase and each cash advance of a credit card with pending installments, with how many are left, what the next one is and when the last one falls due, and apart from them what the card owes without installments.
- **Source:** DEC-296
- **Status:** confirmed
- **Rules:** BR-ACC-039, BR-ACC-028
- **Depends on:** FR-ACC-035
- **Screen notes:** UI-ACC-008

### FR-ACC-037 — How a movement changes the next payments

- **Statement:** Before recording a purchase or a cash advance with a credit card, or money that comes back to it, the user can see how the next payment of the card and the one after it change.
- **Source:** DEC-296, DEC-307
- **Status:** confirmed
- **Rules:** BR-ACC-038, BR-ACC-013, BR-TRX-031
- **Depends on:** FR-ACC-035, FR-TRX-008, FR-TRX-031, FR-TRX-034
- **Screen notes:** UI-TRX-004, UI-TRX-009, UI-ACC-001

### FR-ACC-038 — Installments of what a credit card already owed

- **Statement:** The user can say, when they create a credit card with a debt or later, that all or part of what the card owes without installments is paid in installments, giving what they paid the last time or how many are left; the system shall plan them. They can take it back while none of them was paid.
- **Source:** DEC-297
- **Status:** confirmed
- **Rules:** BR-ACC-040, BR-ACC-041, BR-ACC-028
- **Depends on:** FR-ACC-011, FR-ACC-014, FR-ACC-035
- **Screen notes:** UI-ACC-009

### FR-ACC-039 — Other installments for what a credit card has in them

- **Statement:** The user can change in how many installments what is left of a purchase, a cash advance or another part of the debt of a credit card is paid, and its monthly rate; before they do, the system shall show how the next payments of the card and the interest change.
- **Source:** DEC-298
- **Status:** confirmed
- **Rules:** BR-ACC-042, BR-ACC-041, BR-ACC-013
- **Depends on:** FR-ACC-014, FR-ACC-035, FR-ACC-038
- **Screen notes:** UI-ACC-010

### FR-ACC-040 — All the debt of a credit card in a new term

- **Statement:** The user can put everything that a credit card owes in a new number of installments, all of it with the same monthly rate; before they do, the system shall show that rate and how the next payments of the card and the interest change.
- **Source:** DEC-299
- **Status:** confirmed
- **Rules:** BR-ACC-043, BR-ACC-013, BR-ACC-028
- **Depends on:** FR-ACC-035, FR-ACC-038, FR-ACC-039
- **Screen notes:** UI-ACC-011

### FR-ACC-041 — Another rate or other days for what a credit card owes

- **Statement:** When the user changes the rate or the days of a credit card that has something in installments, the system shall move to the new payment day what no closed statement has charged yet, and the user can say whether the new rate is only for what is recorded from then on, which is what the system proposes, or also for what is already owed; before they confirm, the system shall show how the next payments of the card and the interest change.
- **Source:** DEC-300
- **Status:** confirmed
- **Rules:** BR-ACC-015, BR-ACC-034, BR-ACC-042
- **Depends on:** FR-ACC-009, FR-ACC-014, FR-ACC-030, FR-ACC-035
- **Screen notes:** UI-ACC-012

### FR-ACC-042 — Pay a credit card

- **Statement:** The user can pay a credit card from one of their accounts in a single payment: what it asks for, which the system proposes, everything that is owed, or any other amount. With more than what it asks for, they say whether to finish sooner or to pay less each month and which debt goes down. When it is the bank that asked for another amount, they say so, and the difference is interest. Before they confirm, the system shall show how the next payments of the card change and what is missing or the interest that is saved. The system shall offer it as well to who starts a transfer to a credit card that has installments, and to who pays one of them.
- **Source:** DEC-301, DEC-302, DEC-303, DEC-308
- **Status:** confirmed
- **Rules:** BR-ACC-044, BR-ACC-045, BR-ACC-046, BR-ACC-047, BR-ACC-028, BR-ACC-038, BR-ACC-004
- **Depends on:** FR-ACC-023, FR-ACC-024, FR-ACC-035, FR-PLN-005
- **Screen notes:** UI-ACC-013

### FR-ACC-043 — Say what the statement of a credit card asks for

- **Statement:** The user can say how much the last statement of a credit card asks for before paying it, and return to what was calculated. The system shall show what the difference is, ask for that amount as the minimum payment until it is paid or another statement closes, and calculate the next payments as before.
- **Source:** DEC-304
- **Status:** confirmed
- **Rules:** BR-ACC-047, BR-ACC-046, BR-ACC-034, BR-ACC-038
- **Depends on:** FR-ACC-030, FR-ACC-035, FR-ACC-042
- **Screen notes:** UI-ACC-014

### FR-ACC-044 — How the bank charges, seen in what it asks for

- **Statement:** When the user pays a credit card, or says how much its statement asks for, with the amount that the card would ask for if its bank charged in another way, the system shall propose that the bank always charges in that way. The user accepts it, and the card charges so from then on and for what is pending, or says that it is only this time.
- **Source:** DEC-306
- **Status:** confirmed
- **Rules:** BR-ACC-048, BR-ACC-037, BR-ACC-046, BR-ACC-047
- **Depends on:** FR-ACC-033, FR-ACC-042, FR-ACC-043
- **Screen notes:** UI-ACC-013, UI-ACC-014

## Business rules

### BR-ACC-001 — Account name

- **Rule:** The name is required, 1–30 characters with spaces counted, and unique among the user's accounts. Uniqueness ignores letter case and accents.
- **On violation:** The account is not saved and the name is indicated as invalid or duplicated.
- **Source:** SRC L28, L60
- **Status:** assumed
- **Assumption:** Length and uniqueness are from the source; ignoring case and accents is a team proposal.
- **Applies to:** FR-ACC-001, FR-ACC-009

### BR-ACC-002 — Account description

- **Rule:** The description is optional: empty, or up to 500 characters with spaces counted (DEC-167).
- **On violation:** The account is not saved.
- **Source:** SRC L28, L60; DEC-034, DEC-167
- **Status:** confirmed
- **Notes:** The source made every field of the main section required; DEC-167 made the description optional.
- **Applies to:** FR-ACC-001, FR-ACC-009

### BR-ACC-003 — Initial balance

- **Rule:** The initial balance defaults to 0 and has two decimals. For credit card, loan and mortgage accounts it is the current debt, stored as a negative amount with absolute value up to 999,999,999.99; for credit cards its absolute value cannot exceed the credit limit. For every other type it is between 0 and 999,999,999.99.
- **On violation:** The value is rejected.
- **Source:** SRC L28; DEC-001, DEC-007, DEC-045
- **Status:** confirmed
- **Applies to:** FR-ACC-001

### BR-ACC-004 — Balances cannot go negative, except on debt-type accounts

- **Rule:** No operation may leave a general, cash, checking, savings, bonus, insurance or investment account with a balance below 0. A credit card balance cannot go below −(credit limit). Loan and mortgage balances have no lower bound. What the pockets of an account hold is not used either (BR-ACC-032).
- **On violation:** The operation is rejected and the account and its available balance are indicated.
- **Source:** SRC L128; DEC-001
- **Status:** confirmed
- **Applies to:** FR-TRX-002, FR-TRX-003, FR-TRX-025, FR-TRX-027, FR-DBT-001, FR-DBT-004, FR-PLN-005

### BR-ACC-005 — Sufficiency is checked per account

- **Rule:** Whether an operation is allowed depends only on the balance of the account it affects, never on the overall balance.
- **On violation:** See BR-ACC-004.
- **Source:** SRC L130
- **Status:** confirmed
- **Applies to:** FR-TRX-002, FR-TRX-003, FR-DBT-001, FR-PLN-005

### BR-ACC-006 — Minimum balance alert behavior

- **Rule:** When turned on, the threshold defaults to 0 and accepts 0 to 999,999,999.99. The alert fires when what can be used of the account is ≤ threshold: its balance less what its pockets hold (BR-ACC-032) or, on a credit card account, its available credit (credit limit − debt). What moves the balance and what goes in or out of a pocket can set it off. Loan and mortgage accounts do not have it: their balance is a debt until it is paid. The alert fires once each time the condition becomes true, not again until it has become false.
- **On violation:** An alert sent for an account that does not have it is not kept; the account is saved.
- **Source:** SRC L52; DEC-004, DEC-045, DEC-293, DEC-321
- **Status:** assumed
- **Assumption:** Firing once per crossing is a team proposal to avoid repeated notifications; the rest is decided.
- **Applies to:** FR-ACC-004

### BR-ACC-007 — Maximum balance alert behavior

- **Rule:** When turned on, a threshold between 0.01 and 999,999,999.99 is required. The alert fires when the balance is ≥ threshold, once each time the condition becomes true. The threshold never limits the balance. Credit card, loan and mortgage accounts do not have it: their balance is never above 0 while something is owed.
- **On violation:** Turning the alert on without a threshold is rejected. An alert sent for an account that does not have it is not kept; the account is saved.
- **Source:** SRC L53; DEC-004, DEC-293
- **Status:** assumed
- **Assumption:** The threshold range and firing once per crossing are team proposals.
- **Applies to:** FR-ACC-005

### BR-ACC-008 — Fields locked after the first transaction

- **Rule:** An account's currency, type and initial balance can be changed only while the account has no transactions.
- **On violation:** The change is rejected with the reason.
- **Source:** DEC-020
- **Status:** assumed
- **Assumption:** The currency lock is decided; locking type and initial balance is a team proposal, because both change past balances and validations.
- **Applies to:** FR-ACC-009

### BR-ACC-009 — Accounts in use cannot be deleted

- **Rule:** An account cannot be deleted while any transaction (including deleted ones kept by soft delete), planned payment, budget, goal or debt references it.
- **On violation:** Deletion is refused, naming what references the account.
- **Source:** DEC-020
- **Status:** confirmed
- **Notes:** Soft-deleted transactions are included so that deleting an account never breaks the stored history.
- **Applies to:** FR-ACC-010

### BR-ACC-010 — Credit card data validation

- **Rule:** Credit limit is required, 0.01 to 999,999,999.99. Interest rate is required, between 0% and 100% with up to four decimals. Rate type is required: EA, MV or NAMV.
- **On violation:** The account is not saved.
- **Source:** SRC L192, L212; DEC-018, DEC-033, DEC-046, DEC-275
- **Status:** assumed
- **Assumption:** Numeric ranges are team proposals; the fields are decided.
- **Applies to:** FR-ACC-011

### BR-ACC-011 — Loan and mortgage data validation

- **Rule:** Interest rate is required, 0% to 100% with up to four decimals; rate type is required (EA, MV or NAMV); term is required, 1 to 480 months.
- **On violation:** The account is not saved.
- **Source:** DEC-046
- **Status:** assumed
- **Assumption:** Numeric ranges are team proposals; the fields are decided.
- **Applies to:** FR-ACC-012

### BR-ACC-012 — Rate type conversion

- **Rule:** Every rate is converted to a monthly effective rate i before calculating: from EA, i = (1 + EA)^(1/12) − 1; from MV, i = MV; from NAMV, i = NAMV ÷ 12.
- **On violation:** —
- **Source:** DEC-046
- **Status:** confirmed
- **Applies to:** FR-ACC-011, FR-ACC-012, FR-ACC-014, FR-ACC-015

### BR-ACC-013 — Installment plan for credit card purchases and cash advances

- **Rule:** For an amount P in n installments with monthly rate i, every installment is the same, calculated as in BR-ACC-014. On a card whose installments go down (BR-ACC-037), installment k repays principal P ÷ n plus interest i × (outstanding principal before installment k). On a card that charges the first payment without interest (BR-ACC-037), the first installment of a purchase in 2 or more has principal only and the second one has the interest of both. A movement in one installment has a plan only when it has interest, which is then i × P (BR-TRX-032); a purchase free of interest has principal only. Amounts are rounded to two decimals and the last installment absorbs rounding differences. The installments fall due with the statements of the card (BR-ACC-034); without its days, the first one month after the purchase or advance. Editing the movement calculates them again only when its type, card, amount, number of installments, interest or date changes; otherwise they stay as they are, also when it was put in installments another day (BR-ACC-041) or in others (BR-ACC-042, BR-ACC-043).
- **On violation:** —
- **Source:** SRC L192; DEC-046, DEC-295, DEC-297, DEC-298, DEC-299
- **Status:** assumed
- **Assumption:** The method is decided; the first due date and rounding treatment are team proposals.
- **Applies to:** FR-ACC-014

### BR-ACC-014 — Fixed-installment plan for loans and mortgages

- **Rule:** For an outstanding debt P, n months and monthly rate i > 0, every installment is P × i ÷ (1 − (1 + i)^(−n)); with i = 0 it is P ÷ n. Each installment splits into interest (i × outstanding) and principal (installment − interest). Amounts are rounded to two decimals and the last installment absorbs rounding differences. The first installment falls due one month after the plan starts.
- **On violation:** —
- **Source:** DEC-046
- **Status:** assumed
- **Assumption:** The method is decided; the first due date and rounding treatment are team proposals.
- **Applies to:** FR-ACC-015

### BR-ACC-015 — What a change of rate reaches

- **Rule:** Changing the interest rate, that of cash advances or the rate type of an account affects only plans created afterwards; existing plans keep the rate they started with, unless the user changes that of one of them (BR-ACC-042), puts all the debt in a new term (BR-ACC-043) or, in a credit card, says that the new rate is also for what is already owed. In this last case each plan whose rate was the one that changed has the new one: that of purchases for a purchase, that of cash advances for a cash advance, and either of them for another part of the debt (BR-ACC-041). The new rate is charged on what no closed statement has charged yet (BR-ACC-042), over the same number of installments and the same dates. Plans free of interest, and those with another rate, keep theirs. What a payment ahead or a refund replaced in the ones that change (BR-ACC-029, BR-TRX-031) is calculated again in the same way.
- **On violation:** —
- **Source:** DEC-046, DEC-298, DEC-299, DEC-300
- **Status:** confirmed
- **Applies to:** FR-ACC-009, FR-ACC-014, FR-ACC-041

### BR-ACC-016 — How installments are recorded

- **Rule:** A credit card purchase is an expense on the card for its full amount at the moment it is recorded. Confirming an installment records a transfer from the paying account to the debt-type account for the principal, plus an expense for the interest in the "Loans, interest" category. The paying account is chosen at confirmation. Paying a credit card whole records all its installments at once (BR-ACC-045).
- **On violation:** —
- **Source:** DEC-046, DEC-301
- **Status:** assumed
- **Assumption:** Choosing the paying account at confirmation is a team proposal; the recording scheme is decided.
- **Applies to:** FR-ACC-014, FR-ACC-015, FR-PLN-005

### BR-ACC-017 — Balance chart of the account detail

- **Rule:** The chart shows the account's end-of-day balance for each of the last 30 days, labelled at today − 30, today − 20, today − 10 and today, using the device time zone.
- **On violation:** —
- **Source:** SRC L18
- **Status:** assumed
- **Assumption:** The source gives the four labels; plotting every day between them is a team proposal.
- **Applies to:** FR-ACC-008

### BR-ACC-018 — Which accounts can be joint

- **Rule:** Only accounts that are not debt accounts can be joint: general, cash, checking, savings, bonus, insurance and investment. Credit cards, loans and mortgages cannot. A joint account is never shared with a group (FR-GRP-004). An account with pockets is not joint (BR-ACC-032).
- **On violation:** Sharing is not offered.
- **Source:** DEC-104, DEC-122, DEC-253
- **Status:** confirmed
- **Applies to:** FR-ACC-016

### BR-ACC-019 — Money in and out of a joint account

- **Rule:** Shared incomes and expenses are recorded only in joint accounts. Money enters a joint account by a transfer from a member's own account or by an income a member records in it, which is an income of theirs (DEC-254); the other members are told. Any member records an outflow (an expense, or a transfer out) directly, under the normal rules (BR-ACC-004, BR-ACC-020, BR-TRX-009); each outflow posts an event in the activity (FR-SHR-007) ("<member> spent/withdrew <amount> from <account>") and notifies the other members (BR-NOT-008). Nobody approves it.
- **On violation:** —
- **Source:** DEC-105, DEC-117, DEC-254
- **Status:** confirmed
- **Applies to:** FR-ACC-017

### BR-ACC-020 — Joint account writes are online and serialized

- **Rule:** Recording, editing or deleting a transaction of a joint account, transfers from or to it and confirming planned payments charged to it included, and disabling or deleting the account (DEC-220), needs a connection: it goes straight to the server and is shown as saved only when the server confirms it. Offline, the account shows its last copy and recording is refused with a notice. The server takes the joint account's lock in the fixed order of shared things and applies the latest-transaction rule; when another member recorded first, the request is rejected with a clear message and the device refreshes the account.
- **On violation:** Nothing is recorded.
- **Source:** DEC-104
- **Status:** confirmed
- **Applies to:** FR-ACC-017, FR-ACC-018

### BR-ACC-021 — Authors of joint account transactions

- **Rule:** Each transaction of a joint account keeps its author. Only the author edits or deletes it. Its category, payment method and tags are the author's; other members see the category and payment method read-only (name, icon and color) and never the author's tags.
- **On violation:** The change is not offered.
- **Source:** DEC-104, DEC-115
- **Status:** confirmed
- **Applies to:** FR-ACC-017, FR-ACC-018

### BR-ACC-022 — Planned payments on a joint account

- **Rule:** A planned payment charged to a joint account belongs to the member who created it; only that member gets its reminders and confirms it.
- **On violation:** —
- **Source:** DEC-104
- **Status:** confirmed
- **Applies to:** FR-PLN-001, FR-ACC-017

### BR-ACC-023 — What each member counts

- **Rule:** The joint account's balance counts in every member's total balance and balance statistics. Each member's spending, cash-flow and category statistics and their budgets count only the transactions that member recorded.
- **On violation:** —
- **Source:** DEC-104
- **Status:** confirmed
- **Applies to:** FR-ACC-019, FR-STA-001, FR-BUD-001

### BR-ACC-024 — Transactions of a deleted member

- **Rule:** When a member deletes their data or profile, their transactions in the joint account stay, with author "Deleted user" and without category or payment method; amount, date and note are kept, and the balance does not change.
- **On violation:** —
- **Source:** DEC-104, DEC-106
- **Status:** confirmed
- **Applies to:** FR-SHR-006

### BR-ACC-025 — Joint account membership

- **Rule:** A joint account follows the common sharing rules (BR-SHR-001 to BR-SHR-004): at most 10 people counting the owner; when one person is left it becomes that person's ordinary account. Its transactions and balance are visible to every member; the account's history from before it was shared included, with its shared fixed expenses and the parts already paid. A transaction corrected into an account the others do not see stops being visible to them.
- **On violation:** —
- **Source:** DEC-104, DEC-107, DEC-285
- **Status:** confirmed
- **Applies to:** FR-ACC-016, FR-ACC-021

### BR-ACC-026 — Leaving a joint account with planned payments

- **Rule:** A person cannot leave a joint account while they have planned payments charged to it with at least one occurrence still pending; the refusal states how many. When the owner removes a member, that member's planned payments charged to the account end: pending occurrences are deleted, a payment without confirmed occurrences is deleted, and a recurring payment with confirmed occurrences ends on the date of the last confirmed one. An account passed to another member takes the next free name suffix " (2)", " (3)" when that member already has an account with its name, and its currency is added to that member's currencies when missing. Shared fixed expenses do not count: they pass to the account's new owner (DEC-148).
- **On violation:** Leaving is refused with the number of planned payments.
- **Source:** DEC-137, DEC-148
- **Status:** confirmed
- **Applies to:** FR-ACC-021, FR-SHR-003

### BR-ACC-027 — Cards and their account

- **Rule:** A debit card always has an account, of type savings, checking or general and enabled, and a name of 1 to 30 characters, spaces counted. A user without such an account cannot create one. An account can have several. The card has no balance: what is paid with it leaves its account. A credit card has the name, debt and limit of its own record and can have no account, or the savings, checking or general account it is paid from. An account with cards cannot change to a type that has none. Deleting an account deletes its debit cards and leaves its credit cards without account. Deleting a debit card changes no transaction; a credit card is deleted with its own record. The debit card of a disabled account does not change, except to move to another account (DEC-195).
- **On violation:** The card is not saved and the user is told why.
- **Source:** DEC-235, DEC-247, DEC-310
- **Status:** confirmed
- **Applies to:** FR-ACC-001, FR-ACC-009, FR-ACC-010, FR-ACC-022

### BR-ACC-028 — What a card owes and who pays it

- **Rule:** A credit card owes its negative balance; one with a balance of 0 or more owes nothing. Of what it owes, the principal of its pending installments is paid by them (BR-ACC-016) and the rest, which includes what is missing of an installment paid in part (BR-ACC-044), by a transfer, or all of it in one payment (BR-ACC-045). The account proposed to pay a card, or an installment of a card, loan or mortgage, is the one that paid it last; when that one is in the same currency and has less than what is to be paid, the first account in that currency that has enough, and without any the one that paid last or the first in that currency. Debt accounts and disabled ones are never proposed. For a credit card with the account it is paid from (FR-ACC-022), that account takes the place of the one that paid last. The amount is proposed only when the account is in the currency of the card. The user can change both.
- **On violation:** —
- **Source:** DEC-236, DEC-301, DEC-302
- **Status:** confirmed
- **Applies to:** FR-ACC-023, FR-ACC-042, FR-PLN-005

### BR-ACC-029 — Installments paid ahead

- **Rule:** The amount paid ahead is from 0.01 to the pending principal of the plan, and is accepted only when the plan has pending installments and none of them is overdue. It goes whole to the principal. The pending installments are then calculated again from the principal left, with the monthly rate and the method of the plan (BR-ACC-013, BR-ACC-014), on the same dates, starting with the next one, whose interest is a whole month on the principal left. With "fewer installments" each one keeps its size and the last ones disappear; with "lower installments" their number is kept. A payment of the whole pending principal leaves none. Interest of the first month that was waiting for the second payment (BR-ACC-013) is still owed: it stays in the next installment, which has nothing else when everything was paid ahead. The payment is a transfer to the card, loan or mortgage account, or a repayment of a bank loan, whose due date becomes that of its last installment when it was that before. From an account in another currency, what leaves it is converted (BR-PLN-010); a bank loan is paid in its own currency (BR-DBT-003). It can be deleted while it is the latest transaction of its accounts (BR-TRX-010), and then the installments it replaced return with their dates and amounts. What is paid ahead with a payment of a whole credit card, which covers what is overdue first, changes the installments in the same way (BR-ACC-044).
- **On violation:** Nothing is recorded, and the user is told whether nothing is pending, there are overdue installments, or the amount is above what is pending.
- **Source:** DEC-241, DEC-295, DEC-301
- **Status:** confirmed
- **Applies to:** FR-ACC-024, FR-ACC-042

### BR-ACC-030 — Handling fee

- **Rule:** A card has at most one handling fee: an amount from 0.01 to 999,999,999.00, an expense that repeats every month, every 3 months or every year without an end, whose first payment is today or later on a day from 1 to 28, which every month has. It is charged to the account of a debit card, or to the credit card itself, in the currency of that account. It follows its debit card to another account of the same currency; the card cannot move to an account of another currency, nor its account change its currency, while there is a fee. Removing the fee, or its card, removes the charges that are owed and to come; the expenses already recorded stay.
- **On violation:** Nothing is saved and the user is told why.
- **Source:** DEC-248
- **Status:** confirmed; the days 1 to 28 and one fee for each card are `assumed`
- **Applies to:** FR-ACC-022, FR-ACC-025

### BR-ACC-031 — What is owed of a handling fee

- **Rule:** Every charge whose date is today or earlier and was neither paid nor skipped is owed, and what is owed is their sum, with the amount the fee has now. Paying it records one expense for each charge, the oldest first, while the balance of the account, or what is left of the limit of a credit card, covers it whole. The first charge that is not covered stops the ones after it, which go on being owed.
- **On violation:** When not even the oldest one is covered nothing is recorded, and the user is told.
- **Source:** DEC-248
- **Status:** confirmed; that a charge is not paid in part is `assumed` (Q-ACC-006)
- **Applies to:** FR-ACC-026

### BR-ACC-032 — Pockets

- **Rule:** Only general, cash, checking and savings accounts that are enabled and not joint have pockets, up to 10 each. Names are unique in the account, ignoring letter case and accents, and have 1 to 30 characters. What the pockets hold is part of the balance and is never above it; the available money is the balance less what they hold. Money is put in up to what is available and taken out up to what the pocket holds, from 0.01. No operation leaves the balance below what the pockets hold. While an account has pockets its currency is not changed, nor its type to one without them. Only a pocket that holds nothing is deleted, and its history with it; one that a goal saves in is not deleted. The pockets go with their account.
- **On violation:** The operation is refused; when the balance is enough but the money is in pockets, the user is told to take it out first.
- **Source:** DEC-253, DEC-279, DEC-309
- **Status:** confirmed
- **Applies to:** FR-ACC-027, FR-ACC-028, FR-TRX-002, FR-TRX-003

### BR-ACC-033 — Balance adjustment

- **Rule:** A balance is never overwritten: the difference between what the account really holds and what the system has is an expense when there is less money, or more is owed, and an income when there is more money or less is owed. It needs a category and follows every rule of its type. In a credit card, a loan or a mortgage that owes less nothing is proposed, because it is not money earned (BR-TRX-003): what lowers it is a payment, or a refund in a card.
- **On violation:** nothing is proposed; the user is told that the balance is already that one, or that a payment is missing.
- **Source:** DEC-259, DEC-281
- **Status:** confirmed
- **Applies to:** FR-ACC-029

### BR-ACC-034 — Billing cycle of a credit card

- **Rule:** The cut-off day and the payment day are whole numbers from 1 to 31, both given or none; a month without that day uses its last one. What happens on a day enters the statement cut on that day or the first one after it, which is paid until the first payment day after the cut. The installments of a purchase or a cash advance fall due on the payment day of its statement and of each following month; without the days, the first falls due one month after the purchase. Changing the days moves the pending installments that no closed statement has charged yet (BR-ACC-042) to the new payment day, with the same amounts. Each one stays in its month or, when that day is already past, goes to the next one; from the first of them on there is one a month, and none in a month that has one charged or paid. A purchase or cash advance of which nothing was charged or paid falls due as one made with the new days. In a card that had no days, each one falls due as if the card had always had them, and one that would be past stays where it was. What was charged before the change is still charged after it. Taking the days away moves nothing. What a payment ahead or a refund replaced (BR-ACC-029, BR-TRX-031) moves in the same way. What is owed without installments (BR-ACC-028) is paid with the statement that it was charged in: the last closed one holds what was not charged after its cut. A statement whose payment day was before the card got its days, because it was created, they changed or what it owed at first was said again later, asks for nothing on that day: what it holds is paid on the first payment day from then on.
- **On violation:** The card is not saved and the user is told whether one of the days is missing or out of range.
- **Source:** DEC-268, DEC-300, DEC-305
- **Status:** confirmed; the month that an installment goes to when the days change is `assumed`
- **Applies to:** FR-ACC-030, FR-ACC-014, FR-ACC-023, FR-ACC-041

### BR-ACC-035 — How an income is shared with the pockets

- **Rule:** The percentage is above 0 and at most 100, with up to two decimals; the pockets of an account add up to 100 at most. The part of each pocket is that percentage of the amount received, rounded down. It is taken from the incomes the user records and from the planned ones they confirm, also those that adjust a balance; not from transfers, debts, refunds or cashback. A corrected income is shared again with the percentages it had when it was recorded, and gives its part back when it goes to another account or is deleted: a pocket gives back at most what it still holds. An income recorded before the pocket took part is not shared when it is corrected. Changing the percentage affects only the incomes from then on. Each part is kept in the history of the pocket as coming from an income.
- **On violation:** The pocket is not saved and the user is told whether the percentage is out of range or the total goes above 100.
- **Source:** DEC-278
- **Status:** assumed
- **Assumption:** The product owner asked for the percentage; the rounding, which incomes count and what happens when one is corrected are team proposals.
- **Applies to:** FR-ACC-031, FR-TRX-001, FR-TRX-025, FR-PLN-005

### BR-ACC-036 — Disabled accounts

- **Rule:** An account can be disabled only while its balance is exactly 0. Disabling it deletes its planned payments that never became a transaction and the pending occurrences of the others. A disabled account keeps its history and cannot be chosen for anything new: transactions, transfers, debts, planned payments, budgets, goals, pockets or cards; a budget or a goal that already had it keeps it. While disabled only its name and description change. It can be enabled again at any time.
- **On violation:** The change is refused, saying that the balance must be 0 or that the account is disabled.
- **Source:** DEC-177, DEC-194, DEC-195
- **Status:** confirmed
- **Applies to:** FR-ACC-032
- **Note:** DEC-177, DEC-194 and DEC-195 named this rule BR-ACC-026 and its requirement FR-ACC-022, identifiers that hold other items. The refusals still travel with the code BR-ACC-026 and the detail `balance_not_zero`, `disabled` or `closed`, which the published versions of the app know.

### BR-ACC-037 — How a credit card charges

- **Rule:** Only a credit card says how it charges, and nothing of it is required. Unless the user says otherwise, its installments are the same every month, the first payment has interest, 1 installment is proposed for everything, and a purchase in one installment has no interest. The installments it remembers for cash advances, for purchases in a currency other than the card's and for the other purchases are whole numbers from 1 to 60. What it remembers is a proposal: each movement can have another number or the opposite interest. A change applies to the movements recorded from then on. The user can also have what is pending calculated again: the pending principal of each plan with interest is spread as the card now charges, with the rate of the plan, over the same number of installments and the same dates. What was paid, the plans free of interest and those already charged in that way do not change. The installments that a payment ahead or a refund replaced (BR-ACC-029, BR-TRX-031) are calculated again as well, so they return in the same way when it is deleted.
- **On violation:** Nothing changes, and the user is told that the number of installments is from 1 to 60.
- **Source:** DEC-295
- **Status:** confirmed
- **Applies to:** FR-ACC-033, FR-ACC-034, FR-ACC-014

### BR-ACC-038 — Payments of a credit card

- **Rule:** A credit card has one payment a month, on its payment day (BR-ACC-034). The first one is that of the last closed statement. Each payment adds up what falls due in its month: the installments, what was charged without installments in the statement it pays (BR-ACC-028) and the charges of the handling fee of that statement that were not recorded yet (BR-ACC-030). An installment that falls due on another day, because it was charged before the days of the card changed (BR-ACC-034), is in the payment of its month, also when that month is before the one of the last closed statement, and that payment is due on the first of its days that is not past. What is overdue is part of the first one: installments, and what was charged without them in a statement whose payment day is past. The minimum payment is the first one with something to pay, as the user says that its statement asks for it when they did (BR-ACC-047), and the next payment is that of the month after it. A card that owes nothing has no payments while no charge of its handling fee was made. Money that enters the card covers its payments from the oldest on, whether it is a payment, a transfer, a refund or a cashback. What lowers installments (BR-ACC-029, BR-TRX-031) is not part of it, and what comes back of something charged without installments after the last cut, and lowers none, lowers what was charged then. What was put in installments without being one purchase (BR-ACC-041) is taken from the oldest that was charged without them, and last from what was missing of an installment (BR-ACC-044). Without the days of the card, a payment is what falls due in the month that starts with the first pending installment, its date is that of the first installment in it, and what is owed without installments is part of the first one.
- **On violation:** —
- **Source:** DEC-296, DEC-300, DEC-304, DEC-305
- **Status:** confirmed; the charges of the handling fee not recorded yet and the payments of a card without its days are `assumed`
- **Applies to:** FR-ACC-035, FR-ACC-037

### BR-ACC-039 — Interest of a credit card

- **Rule:** The interest expected of a purchase, a cash advance or a debt that the card already had (BR-ACC-041), in 2 or more installments, is what was already paid of it, that of its pending installments and what was saved by paying ahead: what it costs when the minimum is always paid. A payment ahead saves the interest of the installments it replaced less that of the ones that took their place (BR-ACC-029); a refund lowers the interest expected and saves nothing. The interest expected, paid and saved of a card is that of those with something pending, added up: one paid whole no longer counts, and one in a single installment never does. That of a debt the card already had counts from the day it was put in installments. What is left to pay in total is what the card owes (BR-ACC-028) plus the interest of every pending installment, and it is never below 0. What the bank charged in an installment instead of what was calculated (BR-ACC-046) is its interest, expected and paid. Late interest is neither.
- **On violation:** —
- **Source:** DEC-296, DEC-297, DEC-303
- **Status:** confirmed
- **Applies to:** FR-ACC-035, FR-ACC-036

### BR-ACC-040 — Installments deduced from the last payment

- **Rule:** Of a debt D at monthly rate i whose last payment was P, each month pays the interest of what is owed and the rest of P lowers it, until nothing is owed; on a card whose installments go down (BR-ACC-037) every month lowers it by (P − i × D) ÷ (1 + i). The number of installments is that of the months it takes. The last one takes what is left; when after one of them what is left with its interest is under a tenth of P, that one takes it too. When a single month is enough the debt is paid whole in the next payment and has no installments.
- **On violation:** P is refused when it does not cover the interest of a month, or when more than 60 months are needed, and the user is told which of both.
- **Source:** DEC-297
- **Status:** confirmed; the tenth of an installment is `assumed`
- **Applies to:** FR-ACC-038

### BR-ACC-041 — What is put in installments

- **Rule:** What a credit card owes without installments (BR-ACC-028) can be put in installments whole or in parts, each part from 0.01 to what is owed that way, and that of a purchase recorded in one installment also up to its amount. Its installments are from 1 to 60, or those deduced from the last payment (BR-ACC-040), and are charged as the card does (BR-ACC-013, BR-ACC-037): with its rate for purchases, with that for cash advances when the user says it is one, without interest, or with another monthly rate from 0 to 100 % with up to 4 decimals. Only a purchase can have the first payment without interest. The first installment falls due on the first payment day of the card from today on, or on the one after it when the user already made that payment; without its days, one month after today. The user can name each part with 1 to 30 characters. Neither the balance nor any transaction changes, but a purchase says its new number of installments. While none of its installments was paid a part can be taken back, and is owed without installments again. In an account without transactions, changing its debt, its type or its currency takes back every part.
- **On violation:** Nothing changes, and the user is told whether the amount is above what is owed without installments, the number is out of range, the rate is not valid, or one of its installments was already paid.
- **Source:** DEC-297
- **Status:** confirmed; the first payment day and taking parts back when the debt changes are `assumed`
- **Applies to:** FR-ACC-038, FR-ACC-039, FR-ACC-040

### BR-ACC-042 — Change of installments

- **Rule:** Only what no closed statement of the card has charged yet changes: the pending installments of the plan that fall due after the payment day of its last closed statement (BR-ACC-034) or, in a card without its days, from today on. Those charged or overdue stay as they are. The principal of the ones that change is calculated again (BR-ACC-013) in the number of installments the user says, from 1 to 60, with the rate they had, without interest, or with another monthly rate from 0 to 100 % with up to 4 decimals, and they are charged in the way they were. A plan free of interest that gets it takes the rate of the card for its kind, unless the user says another, and is charged as the card does (BR-ACC-037). They keep their dates, and those added fall due once a month after the last one, on the payment day of the card or, without it, on the day of the plan. Interest of the first month that was waiting for the second payment is still owed. Neither the balance nor what was paid changes. A purchase none of whose installments was charged or paid says its new number of installments and whether it has interest, and any other keeps what it was recorded with. When none was charged or paid, a single installment without interest is none: what it holds is owed without installments again (BR-ACC-041). What a payment ahead or a refund replaced (BR-ACC-029, BR-TRX-031) is calculated again on the same dates, so deleting that movement gives back the plan with the change.
- **On violation:** Nothing changes, and the user is told whether nothing is left to change, the number is out of range or the rate is not valid.
- **Source:** DEC-298
- **Status:** confirmed; the dates of the ones added are `assumed`
- **Applies to:** FR-ACC-039

### BR-ACC-043 — New term for the whole debt of a card

- **Rule:** Everything that the card owes enters: what is pending of each plan, also what was already charged or is overdue, and what is owed without installments (BR-ACC-028). All of it is paid in the number of installments the user says, from 2 to 60, with the same monthly rate: the average of those it has, weighted by what is owed at each one, where what is free of interest counts as 0 and what has no installments has the rate of the card for purchases; or another one that the user gives, from 0 to 100 % with up to 4 decimals. The average has 12 decimals. The installments are charged as the card does (BR-ACC-037), but the first one always has its interest. Each purchase, cash advance or other part keeps its own plan, and what had no installments becomes one more part (BR-ACC-041). Each plan starts on its next payment date that is not past; one with everything overdue, on the first payment day from today on; and what had no installments, on the payment day of the last closed statement or on the one after it when that is past or all of it was bought later. Without the days of the card, the last two start on the day of the plan and one month after today. A plan gets no installment in a month that it already paid. Interest that was already charged and not paid, and that which was waiting for the second payment (BR-ACC-037), is still owed and goes with the first installment. Neither the balance nor what was paid changes. A purchase none of whose installments was paid says its new number of installments and whether it has interest. What a payment ahead or a refund replaced in those plans (BR-ACC-029, BR-TRX-031) is calculated again in the same way.
- **On violation:** Nothing changes, and the user is told whether the card owes nothing, the number is out of range or the rate is not valid.
- **Source:** DEC-299
- **Status:** confirmed; the dates and the rate of what had no installments are `assumed`
- **Applies to:** FR-ACC-040

### BR-ACC-044 — What a payment of a credit card covers

- **Rule:** Late interest, and any other that is of no installment (BR-ACC-046), is covered before anything else. Then, what the closed statements of the card charged, the overdue included: installments, what was charged without them and the charges of the handling fee (BR-ACC-038). A card without its days asks for its minimum payment instead. A payment below that covers it in the order of the dates and, on each date, the installments before the rest: those that it covers whole are paid, and so are those of the first date that it covers in part, when it reaches all their interest, which goes first. What is missing of them is then owed without installments, with the same date, and no other installment changes. Without the days of the card, what has no installments and the handling fee are the last to be covered. An amount that does not reach that interest pays no installment and only lowers what is asked for. What was charged after the last cut keeps its own payment (BR-ACC-034): nothing paid for the closed statements lowers it. What is paid beyond what the closed statements charged is paid ahead and goes whole to the principal: first to the debt that the user says or, when they say none, to the plan with the highest monthly rate and, among equal ones, to the one that ends last. What one of them does not need goes to the next one in that order; what is owed without installments goes after the plans with interest and before those free of it. Each plan it reaches is calculated again as in BR-ACC-029, with fewer installments unless the user prefers lower ones. Interest that was waiting for the second payment (BR-ACC-013) is not owed when the first installment is paid together with all the rest of its plan; any other is still owed, and what is paid beyond all the principal pays it, plan by plan, while it covers it whole. What is left after that stays in favor of the user. While no closed statement has anything to pay, a payment for the exact amount of the minimum payment covers it in advance, and any other amount is paid ahead whole. What the card has in favor beyond what is owed without installments lowers what is asked for (BR-ACC-038). Everything that is owed today is what the closed statements charged, the principal of all the rest and the interest that is waiting, less what is in favor.
- **On violation:** Nothing is recorded, and the user is told whether the card has nothing to pay or what it asked for is no longer the same.
- **Source:** DEC-301, DEC-302, DEC-303, DEC-305
- **Status:** confirmed; the order among equal rates, what is owed without installments in it and the interest that was waiting are `assumed`
- **Applies to:** FR-ACC-042

### BR-ACC-045 — How a payment of a credit card is recorded

- **Rule:** The payment leaves one enabled account that is not a debt account, proposed as in BR-ACC-028. It records an expense for all the interest it pays, in "Loans, interest" (BR-ACC-016), and a transfer to the card for the rest; neither exists when its amount would be 0. When what the card had in favor pays part of the interest, that part is an expense on the card in the same category. Late interest (BR-ACC-046) is an expense of its own in that category, always from the account that pays. Each installment that is paid is confirmed (FR-PLN-005). A charge of the handling fee that was not recorded yet (BR-ACC-030) stays in favor of the user until it is. From an account in another currency, the amounts that leave it for the card and for the interest are converted (BR-PLN-010), and late interest has its proportional part of the second one. What a payment records is one thing: only note, category and tags of each transaction can be changed, deleting one of them deletes all, and only while all of them, taken together, are the latest of every account they affect (BR-TRX-010, BR-PLN-013). Then the installments it paid are pending again, with what was calculated for them, and those it changed return with their dates and amounts.
- **On violation:** Nothing is recorded, or deleted, and the user is told why.
- **Source:** DEC-301, DEC-303
- **Status:** confirmed; that the handling fee stays in favor until it is recorded is `assumed`
- **Applies to:** FR-ACC-042, FR-TRX-027

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| SRC L128 | The app behaves like a banking app: balances must never be inconsistent. | data integrity |
| SRC L212 | No sensitive payment card data (card numbers, security codes, bank credentials) is requested or stored. | privacy |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-003 | Transactions | Which account types each transaction type accepts. |
| BR-TRX-009 | Transactions | Latest-transaction rule protects balances. |
| FR-CUR-006 | Currencies | Conversion of balances to local currency. |
| BR-STA-001 | Statistics | Excluded accounts are left out of statistics. |
| FR-PLN-005 | Planned payments | Installments are confirmed as planned payments. |
| BR-XCT-010 | Cross-cutting | Confirmation before creating, editing or deleting. |

### BR-ACC-046 — When the bank charges another amount

- **Rule:** When the user says that the bank asked for another amount than the minimum payment, or than everything that is owed today, the difference is interest of that payment. With something overdue, what is above is late interest, except for the interest that the user had said before (BR-ACC-047). Otherwise the interest of the installments in the payment changes, shared in proportion to what each one had or, when none had any, to their principal; when the payment has no installments it is interest of its own. The bank can also have charged only the interest of a debt, or of all of them: that installment has no principal, and those that are left keep their amounts and fall due one month later, so there is one more. Of all these, an amount is taken for the one that changes the interest the least. Nothing else changes, and the next installments are calculated as before. Below, the difference is at most all the interest of the payment. Above, it is at most what makes it the interest of two months on everything that is owed, at the highest rate of the card, or all that is overdue when that is more; beyond that it is not interest, but something that was not recorded. As a help, the late interest is about what is overdue of the principal at its monthly rate, or at the highest one of the card when it has no installments, for the days since its date, in months of 30 days.
- **On violation:** Nothing is recorded, and the user is told that something may be missing, such as a purchase, a cash advance or a charge.
- **Source:** DEC-303, DEC-304, DEC-305
- **Status:** confirmed; the limits, how the difference is shared and the late interest shown as a help are `assumed`
- **Applies to:** FR-ACC-042, FR-ACC-043

### BR-ACC-047 — What the user says that a statement asks for

- **Rule:** While the last closed statement of a credit card with its days (BR-ACC-034) has something to pay, the user can say how much it asks for. The difference with the minimum payment that was calculated is read as in BR-ACC-046, and an amount equal to that payment leaves it as calculated. What the user said is of that payment alone: until it is paid, or until another statement closes, the minimum payment (BR-ACC-038) is what was calculated with that difference, and the payments after it do not change, but for the month more of a debt that was charged only its interest. Paying it, whole or in part, is paying what the bank charged. A part uses first the late interest and the interest that is of no installment, and what is left of them is still asked for; the difference in the interest of an installment is used when that installment is paid. What was said before the payment was overdue is still interest after it, and only what is above it is late interest. Saying another amount replaces it. When a payment is deleted, what it used of it is asked for again.
- **On violation:** Nothing changes, and the user is told that no statement asks for anything, that the card has no days, that the difference cannot be interest or that what was calculated changed on another device.
- **Source:** DEC-304
- **Status:** confirmed; that the difference stays when something else changes what was calculated for that payment is `assumed`
- **Applies to:** FR-ACC-043, FR-ACC-042, FR-ACC-035

### BR-ACC-048 — A way of charging that an amount shows

- **Rule:** While a closed statement of a credit card asks for something, an amount that the user pays, or says that the statement asks for, can show how its bank charges. It is compared with what the minimum payment would be if everything pending with interest were charged again (BR-ACC-037) in each of these ways: the same every month, going down, and with or without interest in the first payment of a purchase. The amount shows one of them when that payment is not the one that was calculated, when what the amount differs from it is at most a twentieth of what it differs from the one that was calculated, and when nothing but that changes in any plan; of several, it shows the one it differs from the least. When the user accepts it, the card charges in that way and what is pending is charged again, nothing is left of what they had said of its last closed statement (BR-ACC-047), and what the amount still differs in is interest of that payment (BR-ACC-046).
- **On violation:** Nothing is proposed, and the amount is read as in BR-ACC-046.
- **Source:** DEC-306
- **Status:** confirmed; how close the amount has to be is `assumed`
- **Applies to:** FR-ACC-044, FR-ACC-042, FR-ACC-043
