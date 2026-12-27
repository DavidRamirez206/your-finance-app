# Open questions

> Single register of every question raised while eliciting and specifying requirements.
> Audience `client`: business meaning or scope, asked to the client. Audience `team`: technical, decided by the team.
> Gaps already settled before the catalog was written are recorded in `decisions.md` (DEC-001 to DEC-046).

## Summary

| ID | Title | Priority | Audience | Status | Blocks |
|---|---|---|---|---|---|
| Q-CUR-001 | Rate used to convert balances | important | client | answered | FR-ACC-013, FR-STA-004, FR-STA-005, FR-STA-006, BR-GOL-003 |
| Q-CUR-002 | Default currencies for users outside Colombia | minor | client | answered | FR-CUR-002 |
| Q-TRX-001 | "Credit card" payment method versus credit card accounts | important | client | answered | FR-TRX-008, BR-TRX-005 |
| Q-PLN-001 | Skipping a planned payment occurrence | minor | client | answered | FR-PLN-008 |
| Q-GOL-001 | Amount already saved when no account is linked | minor | client | answered | BR-GOL-003 |
| Q-STA-001 | Validate the "assets" proposal | important | client | answered | FR-STA-021, BR-STA-015 |
| Q-STA-002 | Validate the gauge formulas | important | client | answered | FR-STA-022, BR-STA-014 |
| Q-STA-003 | Expected income and expenses in the balance forecast | important | client | answered | BR-STA-005 |
| Q-NOT-001 | Rule of the app usage reminder | minor | client | answered | FR-NOT-005, BR-NOT-003 |
| Q-WAR-001 | Validate the warranties proposal | important | client | answered | FR-WAR-002 to FR-WAR-005, BR-WAR-001 to BR-WAR-003 |
| Q-GRP-001 | Validate the group sharing proposal and its release | important | client | answered | FR-GRP-001 to FR-GRP-007, BR-GRP-001 to BR-GRP-005 |
| Q-SET-001 | Default number format | minor | client | answered | BR-SET-003 |
| Q-SET-002 | Text color on feminine palette colors | minor | client | deferred | UI-SET-005 |
| Q-XCT-001 | Trustworthy time for offline transactions | important | team | answered | BR-XCT-007, BR-TRX-007 |
| Q-SET-003 | Legal documents, terms of use and contact address | important | client | answered | FR-SET-007, FR-SET-011, FR-SOC-008 |
| Q-ACC-001 | Incomes recorded directly in a joint account | important | client | answered | BR-ACC-019 |
| Q-ACC-002 | Account types that can be joint | minor | client | answered | BR-ACC-018 |
| Q-ACC-003 | Editing an approved outflow of a joint account | important | client | withdrawn | FR-ACC-018 |
| Q-ACC-004 | Deleting a joint account that has transactions | important | client | answered | FR-ACC-021 |
| Q-DBT-001 | Declining a linked debt whose movement is no longer the latest | important | client | answered | BR-DBT-013 |
| Q-PLN-002 | Remainder of an equal split of a shared fixed expense | minor | client | answered | BR-PLN-015 |
| Q-PLN-003 | Who records the payment of a shared fixed expense | important | client | answered | BR-PLN-016 |
| Q-TEC-001 | Telling users when the backend is down or under maintenance | important | team | deferred | NFR-AVAIL-001 |
| Q-ACC-005 | Paying a card or a loan ahead of its installments | important | client | answered | FR-ACC-024, BR-ACC-029 |
| Q-ACC-006 | Unpaid handling fees: partial charges and interest | minor | client | open | FR-ACC-026, BR-ACC-031 |

All questions were answered on 2026-12-07 by accepting their recommended defaults (DEC-047 to DEC-059), except Q-SET-002, deferred to user tests once the app is built.
Open: Q-SET-003, partially answered by DEC-127 (draft legal documents waiting for the client's review). The questions raised by the sharing decisions were answered on 2026-12-08 (DEC-121 to DEC-126).

## Questions

### Q-CUR-001 — Rate used to convert balances

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L130, L197-199; DEC-006
- **Context:** DEC-006 says statistics convert with the rate of each transaction's date. That fits flows (income, expenses, cash flow). For balances (the overall balance, balance by account or currency, goal progress), converting every past transaction at its own date's rate gives what the money cost, not what it is worth today: USD 100 bought at 4,000 would still count as 400,000 when the dollar is at 4,500.
- **Impact:** Overall balance, balance statistics, net worth and goal progress differ by the exchange-rate movement since each transaction.
- **Options:**
  1. Balances at the rate of the day shown (today's rate for current balances, each day's rate for historical points); flows keep the transaction date's rate — figures show what the money is worth.
  2. Everything at the transaction date's rate — balances never change with the market, but do not reflect real value.
- **Recommended default:** Option 1, the usual practice in finance apps; DEC-006 still governs every flow.
- **Affects:** FR-ACC-013, FR-STA-004, FR-STA-005, FR-STA-006, FR-STA-021, BR-GOL-003
- **Answer:** Recommended default accepted (2026-12-07) — DEC-047

### Q-CUR-002 — Default currencies for users outside Colombia

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** SRC L34
- **Context:** The default currencies are COP and USD. A user whose local currency is, say, EUR would not have their own currency among the defaults.
- **Impact:** First-time setup of non-Colombian users.
- **Options:**
  1. The local currency plus USD (plus COP for Colombian users, which is the same set) — always relevant.
  2. Always COP and USD, plus the local currency if different.
- **Recommended default:** Option 1.
- **Affects:** FR-CUR-002
- **Answer:** Recommended default accepted (2026-12-07) — DEC-048

### Q-TRX-001 — "Credit card" payment method versus credit card accounts

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L103, L117, L192; DEC-044
- **Context:** An expense can use the payment method "credit card" and, separately, be recorded on an account of type credit card. Nothing ties them together, so a user could pick the method "credit card" on a cash account, or "cash" on a credit card account. Installments and interest only work when the expense is on a credit card account.
- **Impact:** Credit statistics, installment plans and data consistency.
- **Options:**
  1. An expense on a credit card account always has payment method "credit card", and the method "credit card" is only allowed on credit card accounts — consistent data, one less choice for the user.
  2. Keep them independent — maximum freedom, inconsistent data possible.
- **Recommended default:** Option 1.
- **Affects:** FR-TRX-008, BR-TRX-005, FR-TRX-028
- **Answer:** Recommended default accepted (2026-12-07) — DEC-049

### Q-PLN-001 — Skipping a planned payment occurrence

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** DEC-021
- **Context:** Occurrences become transactions only when confirmed. Nothing says what happens to an occurrence that did not happen (a bill waived, a month without the expense).
- **Impact:** Without a way to skip, unconfirmed occurrences pile up as pending forever.
- **Options:**
  1. The user can skip an occurrence; it is marked as skipped and creates no transaction.
  2. Unconfirmed occurrences stay pending until the planned payment is edited or deleted.
- **Recommended default:** Option 1.
- **Affects:** FR-PLN-008
- **Answer:** Recommended default accepted (2026-12-07) — DEC-050

### Q-GOL-001 — Amount already saved when no account is linked

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** SRC L169; DEC-025
- **Context:** With linked savings accounts, the amount already saved is computed from their balances. The form also has an "already saved" field (default 0.00), and linking accounts is optional.
- **Impact:** Goals for money kept outside the app.
- **Options:**
  1. Without linked accounts the user types the amount already saved and updates it by hand; with linked accounts it is computed.
  2. A goal must have at least one linked savings account.
- **Recommended default:** Option 1.
- **Affects:** BR-GOL-003, FR-GOL-001
- **Answer:** Recommended default accepted (2026-12-07) — DEC-051

### Q-STA-001 — Validate the "assets" proposal

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L195; DEC-016
- **Context:** "Assets" is listed as a statistics section with no content. The team proposes a net worth section: what the user owns minus what they owe, its trend, the split of assets by account type, and a liquidity indicator.
- **Impact:** Content of a whole statistics section.
- **Options:**
  1. Net worth section as proposed (FR-STA-021, BR-STA-015).
  2. A simpler list of balances of asset-type accounts only.
  3. Drop the section.
- **Recommended default:** Option 1.
- **Affects:** FR-STA-021, BR-STA-015
- **Answer:** Recommended default accepted (2026-12-07) — DEC-052

### Q-STA-002 — Validate the gauge formulas

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L123; DEC-012, DEC-032
- **Context:** The client asked us to define standard formulas for the gauges, with three color zones (orange, yellow, green). Proposal, based on common personal-finance benchmarks (averages over the last 3 complete months; "liquid" means cash, checking and savings accounts):
  - **Balance** — months of expenses covered by liquid balance = liquid balance ÷ average monthly expenses. Orange < 1, yellow 1–3, green ≥ 3.
  - **Cash flow** — savings rate of the current month = (income − expenses) ÷ income. Orange < 0%, yellow 0–20%, green ≥ 20%.
  - **Outlook** — coverage of the next 30 days = (liquid balance + planned and expected income) ÷ (planned payments + expected expenses). Orange < 1, yellow 1–1.2, green ≥ 1.2.
  - **Expenses** — current month's spending against its usual pace = expenses so far ÷ (average monthly expenses × elapsed fraction of the month). Orange > 110%, yellow 90–110%, green < 90%.
  - **Credit** — credit utilization (BR-STA-008). Orange > 50%, yellow 30–50%, green < 30%.
  - **Receivables** — share of money owed to the user that is overdue = overdue lent debts ÷ outstanding lent debts. Orange > 25%, yellow 1–25%, green 0%.
  - **Payables** — debt-to-income ratio (BR-STA-006). Orange > 43%, yellow 36–43%, green < 36%.
- **Impact:** What the first card of the home tells the user.
- **Options:**
  1. Accept the proposal.
  2. Accept with different thresholds (indicate which).
  3. Replace some formulas (indicate which).
- **Recommended default:** Option 1. A gauge without data (for example no credit cards) is shown as not available.
- **Affects:** FR-HOM-014, FR-STA-022, BR-STA-014
- **Answer:** Recommended default accepted (2026-12-07) — DEC-053

### Q-STA-003 — Expected income and expenses in the balance forecast

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L203
- **Context:** The forecast lists initial balance, planned payments, expected expense, expected income and final balance, without saying how "expected" amounts are estimated.
- **Impact:** The forecast and the outlook gauge.
- **Options:**
  1. Expected income and expenses = the average of the last 3 complete months of income and expenses that did not come from planned payments, scaled to the length of the forecast period.
  2. Only planned payments, no estimate — simpler, but ignores everyday spending.
- **Recommended default:** Option 1.
- **Affects:** BR-STA-005, FR-STA-009
- **Answer:** Recommended default accepted (2026-12-07) — DEC-054

### Q-NOT-001 — Rule of the app usage reminder

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** SRC L178
- **Context:** The source asks for a reminder to use the app without saying when.
- **Impact:** How often users are nudged.
- **Options:**
  1. One reminder at 20:00 on days without any recorded transaction.
  2. A daily reminder at a time the user chooses.
  3. A weekly reminder.
- **Recommended default:** Option 1.
- **Affects:** FR-NOT-005, BR-NOT-003
- **Answer:** Recommended default accepted (2026-12-07) — DEC-055

### Q-WAR-001 — Validate the warranties proposal

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L118, L265; DEC-016
- **Context:** The source gives warranty months on a transaction and a list of transactions with warranty. The team proposes: expiry date and status per warranty, a reminder 30 days before expiry, product name and store, and up to 3 photos of the receipt or product.
- **Impact:** Scope of the warranties feature; photos add file storage.
- **Options:**
  1. Accept the full proposal.
  2. Accept without photos.
  3. Keep only the source's scope (months and list).
- **Recommended default:** Option 1.
- **Affects:** FR-WAR-002, FR-WAR-003, FR-WAR-004, FR-WAR-005, BR-WAR-001, BR-WAR-002, BR-WAR-003
- **Answer:** Recommended default accepted (2026-12-07) — DEC-056

### Q-GRP-001 — Validate the group sharing proposal and its release

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** SRC L266; DEC-016
- **Context:** The client wants users to share finances with a partner, family or friends, created by username, but did not know how. The team proposes groups (up to 10 members, invitation and acceptance) where each member chooses accounts to share read-only, members create group budgets, expenses can be split among members (creating debts automatically once accepted), and an activity feed keeps everyone informed. Nothing is shared unless the member chooses to.
- **Impact:** The largest and most complex proposed feature; it touches privacy and several domains.
- **Options:**
  1. Accept the proposal for the first release.
  2. Accept the proposal for a later release, after the core app is out.
  3. Accept part of it (indicate which: shared accounts, group budgets, splits, feed).
- **Recommended default:** Option 2: deliver the core app first, then group sharing as a highlighted update.
- **Affects:** FR-GRP-001 to FR-GRP-007, BR-GRP-001 to BR-GRP-005
- **Answer:** Recommended default accepted (2026-12-07) — DEC-057

### Q-SET-001 — Default number format

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** SRC L32, L427
- **Context:** The meeting examples use comma for thousands (10,000.00), but in Colombia dot for thousands (10.000,00) is common.
- **Impact:** What new users see before changing the setting.
- **Options:**
  1. Default from the country chosen at registration (dot for thousands in Colombia).
  2. Always comma for thousands, as in the meeting examples.
- **Recommended default:** Option 1.
- **Affects:** BR-SET-003
- **Answer:** Recommended default accepted (2026-12-07) — DEC-058

### Q-XCT-001 — Trustworthy time for offline transactions

- **Priority:** important
- **Audience:** team
- **Status:** answered
- **Source:** SRC L116; DEC-010, DEC-014
- **Context:** Transaction time is set by the system, and offline transactions keep the time they were recorded. The device clock can be wrong or changed by the user, which would break the order behind the latest-transaction rule.
- **Impact:** Ordering of transactions, the latest-transaction rule and period statistics.
- **Options:**
  1. Record device time corrected by the clock offset measured at the last contact with the server, and the server's receipt time; reject or flag times that are in the future or before the previous transaction of the account.
  2. Use server receipt time only — trustworthy but wrong for transactions recorded long before reconnecting.
- **Recommended default:** Option 1, to be settled in the technical phase together with the offline design.
- **Affects:** BR-XCT-007, BR-TRX-007, BR-TRX-009
- **Answer:** Recommended default accepted (2026-12-07) — DEC-059

### Q-SET-002 — Text color on feminine palette colors

- **Priority:** minor
- **Audience:** client
- **Status:** deferred
- **Source:** DEC-070
- **Context:** The feminine palette provisionally writes white text on 14 of its 20 pastel colors, with contrast of 1.6:1 to 2.5:1. The alternative writes black on every pastel and white only on plum and berry.
- **Impact:** Look and readability of accounts, tags, goals and groups in the feminine theme.
- **Options:**
  1. Mostly white (provisional).
  2. Black on pastels, white only on plum and berry.
- **Recommended default:** Option 1 until women users compare both once the app is built.
- **Affects:** UI-SET-005, BR-XCT-016
- **Answer:** Deferred to user tests (2026-12-07) — DEC-070

### Q-SET-003 — Legal documents, terms of use and contact address

- **Priority:** important
- **Audience:** client
- **Status:** open
- **Source:** SRC L429-432, L442
- **Context:** The app must show a privacy policy, terms and conditions, and a contact address (FR-SET-007, FR-SET-011). The source asks for them but gives neither the texts nor the address. Google Play requires a privacy policy for every app, and more so for one that stores personal financial data, as this one does; the team does not write legal texts.
- **Impact:** Without the documents the app cannot be published on Google Play; the legal and "about" sections stay empty.
- **Options:**
  1. The client provides the privacy policy, the terms and conditions (English and Spanish) and the contact email.
  2. The client hires a lawyer or a policy service to write them, and then provides them with the contact email.
- **Recommended default:** Option 1 or 2 before the beta; the app shows the documents as provided, in the app's language.
- **Affects:** FR-SET-007, FR-SET-011, AC-SET-007-01, AC-SET-011-01; FR-SOC-008, BR-SOC-007 (terms of use accepted before the chat, required by the Google Play policy on user-generated content, DEC-109)
- **Answer:** Partial (DEC-127): the team prepares drafts of the terms of use and of the privacy policy (Law 1581 of 2012), in Spanish and English, for the client to review with a lawyer. Still open: the client's approval of the final texts and the contact address.

### Q-ACC-001 — Incomes recorded directly in a joint account

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-105
- **Context:** DEC-105 says shared incomes and expenses are recorded in a joint account, and also that money enters a joint account only by a transfer from a member's own account. An income recorded directly in the joint account (for example a refund or a shared payment received) satisfies the first sentence and breaks the second.
- **Impact:** Which transaction types a joint account accepts (BR-ACC-019); contributions (BR-SHR-007) count only transfers today.
- **Options:**
  1. No income is recorded in a joint account: shared money arrives to a member's account and is transferred in.
  2. Members can record incomes directly in the joint account; an income counts as the contribution of whoever recorded it.
- **Recommended default:** Option 1, which keeps "money enters only by transfer" literal and contributions simple.
- **Affects:** BR-ACC-019, BR-SHR-007, FR-ACC-017
- **Answer:** DEC-121 — no income is recorded in a joint account; money enters only by transfer.

### Q-ACC-002 — Account types that can be joint

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** DEC-104
- **Context:** Joint accounts are "cash, savings, debit or equivalent". The app's types that are not debt accounts are general, cash, checking, savings, bonus, insurance and investment.
- **Impact:** Which accounts offer sharing (BR-ACC-018).
- **Options:**
  1. Every type that is not a debt account.
  2. Only general, cash, checking and savings.
- **Recommended default:** Option 1.
- **Affects:** BR-ACC-018
- **Answer:** DEC-122 — every account that is not a debt account.

### Q-ACC-003 — Editing an approved outflow of a joint account

- **Priority:** important
- **Audience:** client
- **Status:** withdrawn
- **Source:** DEC-104, DEC-105
- **Context:** The author of a joint account transaction can edit it under the latest-transaction rule, and every outflow needs approval. Editing the amount of an outflow after it was approved would move money the members did not approve.
- **Impact:** FR-ACC-018, BR-SHR-005.
- **Options:**
  1. The amount, account and type of an approved outflow cannot be edited; note and category can. To correct it, the author deletes it (if it is the latest) and requests again.
  2. Any change of the amount opens a new approval event; the change applies only when approved.
  3. Lowering the amount applies at once; raising it needs approval.
- **Recommended default:** Option 1.
- **Affects:** FR-ACC-018, BR-SHR-005
- **Answer:** No longer applies: DEC-117 removed approvals; an outflow is edited or deleted under the normal rules (only its author, only when it is the latest).

### Q-ACC-004 — Deleting a joint account that has transactions

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-104; BR-ACC-009 (D20)
- **Context:** The owner "can delete" a joint account, telling every member. BR-ACC-009 forbids deleting an account that has transactions, and a joint account holds the transactions of several people, which hold up their contributions and goals.
- **Impact:** FR-ACC-021; members' history and contributions.
- **Options:**
  1. The same rule as every account: a joint account can be deleted only without transactions; otherwise the owner can leave (the account passes to the longest-standing member).
  2. The owner can delete it with transactions; every member's transactions disappear with it.
  3. Deleting it turns it into an ordinary account of each member, splitting the balance by contribution.
- **Recommended default:** Option 1.
- **Affects:** FR-ACC-021, BR-ACC-009
- **Answer:** DEC-123 — it cannot be deleted with transactions; the owner can leave it.

### Q-ACC-005 — Paying a card or a loan ahead of its installments

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-236; BR-ACC-013, BR-ACC-014, BR-ACC-016
- **Context:** Installments are created with the purchase or the loan and paid one by one. Someone can also transfer more to the card or the loan than what has no installments: its debt goes down, but the installments still pending do not change, so confirming them all would pay more than what is owed.
- **Impact:** upcoming planned payments, the balance forecast and the debt-to-income ratio of whoever pays ahead.
- **Options:**
  1. Paying ahead settles the last installments first: the plan gets shorter and each installment stays the same.
  2. Paying ahead keeps the number of installments and lowers each one, with the interest calculated again.
  3. The user chooses between both each time, as banks offer.
- **Recommended default:** Option 3, with option 1 proposed because it saves more interest.
- **Affects:** FR-ACC-024, BR-ACC-029
- **Answer:** DEC-241 — option 3.
- **Affects:** FR-ACC-014, FR-ACC-015, FR-ACC-023, BR-ACC-016
- **Answer:** —

### Q-ACC-006 — Unpaid handling fees: partial charges and interest

- **Priority:** minor
- **Audience:** client
- **Status:** open
- **Source:** DEC-248
- **Context:** Bancolombia lists the handling fee among the "charges in process" of an account, a debt that is subtracted from the money when there is some. It does not say whether it takes part of a fee when the account does not have it whole, nor whether what is owed has interest.
- **Impact:** what is owed after a deposit smaller than one fee.
- **Options:**
  1. Each fee is paid whole and has no interest.
  2. What there is in the account is taken as part of the oldest fee.
- **Recommended default:** Option 1, which is what is built.
- **Affects:** FR-ACC-026, BR-ACC-031
- **Answer:** —

### Q-DBT-001 — Declining a linked debt whose movement is no longer the latest

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-113; SRC L125-128, L186
- **Context:** Declining a linked debt deletes it, together with the lender's movement. A debt is a transaction, and only the latest transaction of an account can be deleted. If the lender recorded something else in that account before the friend declined, the movement can no longer be deleted.
- **Impact:** BR-DBT-013.
- **Options:**
  1. In that case the debt stays as the lender's ordinary debt, with the friend as an unlinked counterparty, and the lender is told.
  2. The friend cannot decline any more once the lender's movement is not the latest: only accept.
  3. The movement is deleted anyway, as an exception to the latest-transaction rule.
- **Recommended default:** Option 1.
- **Affects:** BR-DBT-013, FR-DBT-011
- **Answer:** DEC-124 — it stays as the lender's ordinary debt, unlinked, and the lender is told.

### Q-PLN-002 — Remainder of an equal split of a shared fixed expense

- **Priority:** minor
- **Audience:** client
- **Status:** answered
- **Source:** DEC-114
- **Context:** 100.00 split in 3 equal parts leaves 0.01 that no part can hold. The shares must add up exactly to the amount.
- **Impact:** BR-PLN-015.
- **Options:**
  1. One cent more to the first members by seniority, the owner first (100.00 → 33.34, 33.33, 33.33).
  2. The whole remainder to the owner.
- **Recommended default:** Option 1.
- **Affects:** BR-PLN-015
- **Answer:** DEC-125 — one cent each by seniority, the owner first.

### Q-PLN-003 — Who records the payment of a shared fixed expense

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-114
- **Context:** Each member transfers their share to the joint account, and the expense is paid from the joint account. Somebody must record that payment, and planned payments are confirmed by their owner.
- **Impact:** BR-PLN-016.
- **Options:**
  1. The owner of the plan confirms the payment of each occurrence, as a planned payment of theirs charged to the joint account; it needs no new approval while the amount does not change.
  2. The system records it by itself on the due date, if the balance allows it.
  3. Any member can confirm it.
- **Recommended default:** Option 1.
- **Affects:** BR-PLN-016, FR-PLN-009
- **Answer:** DEC-126 — any member records the payment from the joint account.


### Q-DBT-002 — Rejecting a repayment whose movement is no longer the latest

- **Priority:** blocking
- **Audience:** client
- **Status:** answered
- **Source:** DEC-113, BR-DBT-014
- **Context:** The borrower records a repayment from their account and it counts for both at once. When the lender rejects it, it is reverted for both and the borrower's account gets the money back. But the borrower may have recorded other transactions in that account meanwhile, and only the latest transaction of an account can be deleted (BR-TRX-010). DEC-124 settled the same situation for a declined debt, not for a rejected repayment.
- **Impact:** FR-DBT-012 cannot be built without knowing what a rejection does in that case.
- **Options:**
  1. The repayment stops counting for both and the borrower's movement stays as an ordinary expense of theirs, which they are told about and handle themselves.
  2. The lender cannot reject once the borrower's movement is no longer the latest; they can only confirm.
  3. The rejection records the opposite movement in the borrower's account (the money comes back as a new transaction).
- **Recommended default:** Option 1, the same idea as DEC-124.
- **Affects:** BR-DBT-014, FR-DBT-012, AC-DBT-012-03
- **Answer:** DEC-141.

### Q-DBT-003 — What an accepted change of amount or currency does to what is already recorded

- **Priority:** blocking
- **Audience:** client
- **Status:** answered
- **Source:** DEC-113, BR-DBT-013
- **Context:** After acceptance, a change of amount, currency or due date applies to both "under the latest-transaction rule". The due date changes nothing in the accounts. A change of amount or currency, however, would change the movement each one recorded when the debt was created (money out of the lender's account, into the borrower's), and those movements may no longer be the latest of their accounts; there may also be repayments already recorded.
- **Impact:** FR-DBT-013.
- **Options:**
  1. Only the due date can be changed after acceptance; amount and currency change through an increase or a repayment of the debt, as in ordinary debts.
  2. Amount and currency can be proposed only while both creation movements are still the latest of their accounts and there are no repayments; otherwise the proposal is refused.
  3. The change adjusts only the debt's figures and each person corrects their own account by hand.
- **Recommended default:** Option 2.
- **Affects:** BR-DBT-013, FR-DBT-013, AC-DBT-013-01
- **Answer:** DEC-142.

### Q-DBT-004 — A linked debt in a currency the friend does not have

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-113
- **Context:** The lender chooses the debt's currency. The friend may not have that currency among theirs, and the account where the money arrived or the one a repayment comes from may be in another currency.
- **Impact:** FR-DBT-011, FR-DBT-012.
- **Options:**
  1. On accepting, the currency is added to the friend's currencies (as with split debts, DEC-138); when the account is in another currency, the friend enters the amount that moved in it, as in any debt (BR-DBT-003).
  2. A linked debt can only be accepted by someone who already has the currency.
- **Recommended default:** Option 1.
- **Affects:** BR-DBT-012, FR-DBT-011, FR-DBT-012
- **Answer:** DEC-143.

### Q-PLN-004 — The account and the reminder of each member's share of a shared fixed expense

- **Priority:** blocking
- **Audience:** client
- **Status:** answered
- **Source:** DEC-114, BR-PLN-015
- **Context:** Each member's share is a planned transfer of their own into the joint account, "with that member's reminders". Planned payments today are incomes or expenses with one account and a reminder chosen by their owner (BR-PLN-001); a share is created by the owner of the plan for someone else, who has not chosen an account or a reminder.
- **Impact:** FR-PLN-009, FR-PLN-010.
- **Options:**
  1. The share is created without an account and with the plan's reminder; the member chooses the account each time they confirm it, and can change their own reminder.
  2. Each member sets up their share once (account and reminder) before it starts reminding them.
- **Recommended default:** Option 1.
- **Affects:** BR-PLN-015, FR-PLN-009, FR-PLN-010, AC-PLN-010-01, AC-PLN-010-02
- **Answer:** DEC-144.

### Q-PLN-005 — The payment of the expense itself: category, reminder and who is reminded

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-126, BR-PLN-016
- **Context:** Any member records the payment of each occurrence from the joint account, as an ordinary outflow. The plan needs a category for that expense, and somebody may want a reminder of the payment itself, besides the reminders of the shares.
- **Impact:** FR-PLN-009.
- **Options:**
  1. The owner chooses the category and one reminder when creating the plan; the reminder of the payment goes to every member, and whoever records it uses the plan's category (read only for the others, as in any joint transaction).
  2. The payment has no reminder; only the shares remind.
- **Recommended default:** Option 1.
- **Affects:** BR-PLN-016, FR-PLN-009, AC-PLN-009-07
- **Answer:** DEC-145.

### Q-DBT-005 — Deleting a movement of a linked debt

- **Priority:** important
- **Audience:** client
- **Status:** answered
- **Source:** DEC-113, BR-DBT-001
- **Context:** In an ordinary debt the user deletes its latest movement (the creation deletes the debt; a repayment or increase is undone). In a linked debt the other person's debt depends on those movements: deleting the lender's creation or the borrower's repayment on one side only would leave the two sides different.
- **Impact:** FR-DBT-009 for linked debts. Until it is answered, the movements of a linked debt are not deleted; they change only through accepting, declining, rejecting and adjusting.
- **Options:**
  1. Not deleted, as now: the lender withdraws nothing; a wrong amount is corrected with an adjustment (DEC-142) and a wrong repayment is rejected by the lender.
  2. The lender can withdraw the debt while the friend has not answered, with the usual latest-transaction rule; the friend is told.
- **Recommended default:** Option 2 for a debt not yet answered, option 1 afterwards.
- **Answer:** DEC-149.
- **Affects:** BR-DBT-001, FR-DBT-009, FR-DBT-010

### Q-TEC-001 — Telling users when the backend is down or under maintenance

- **Priority:** important
- **Audience:** team
- **Status:** deferred
- **Source:** NFR-AVAIL-001, NFR-OFFL-001, ADR-0009, ADR-0029
- **Context:** The app already works offline: core operations are recorded on the device, the queue uploads in order when the backend answers again, and a backend that cannot reach the database answers `503` with `Retry-After`. Online-only operations (chat, joint accounts, user search, account deletion, password recovery, server-sent notifications) stop while the backend is down. A backend that is down cannot tell the app anything, and the team plans to move from Cloud Run to its own server.
- **Impact:** what users see during a planned maintenance or an outage; nothing is lost either way.
- **Options:**
  1. Planned maintenance: before it starts, an internal job sends every device an FCM data message with its start and end (ADR-0023, ADR-0029); the app shows a notice for that window.
  2. Unplanned outage: the app tells "no connection" apart from "the server does not answer" and shows one quiet notice that changes are kept and will be uploaded, instead of an error on each online-only action.
  3. A notice that does not depend on the backend (a remote configuration service or a status page): a new technology, so a new ADR.
  4. Monitoring for the team: an uptime check on `/health` that emails the team.
- **Recommended default:** 1, 2 and 4.
- **Answer:** deferred by the product owner on 2026-12-09, to be decided together with the move to an own server.
- **Affects:** NFR-AVAIL-001

