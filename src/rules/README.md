# rules

Business rules shared by the backend and the Android app (ADR-0007, ADR-0016). Pure Kotlin on the JVM
(Java 17 bytecode), with no dependency beyond the Kotlin standard library.

```
./gradlew :rules:test        # run the tests
./gradlew :rules:publish     # publish com.yourfinanceapp:rules (CI, GitHub Packages)
```

Checks return `RuleResult`: a value, or the id of the broken rule (for example `BR-ACC-004`), which the
backend returns in rejections and the app turns into a translated message. Money is `Long` minor units;
intermediate values are `BigDecimal`, rounded half away from zero only at the end (BR-XCT-003).

## Rule map

| Rules | Code |
|---|---|
| BR-TRX-001, BR-CUR-001, BR-XCT-003 | `money/Money.kt` |
| BR-SET-003, BR-XCT-002, DEC-058 | `money/NumberFormat.kt` |
| BR-XCT-001, BR-XCT-003 | `money/AmountExpression.kt` |
| BR-ACC-001, BR-CAT-003, BR-TAG-001 (name keys), BR-XCT-004, BR-AUT-007 | `text/TextRules.kt` |
| BR-TRX-020, BR-SET-004, BR-HOM-002 | `time/Periods.kt` |
| BR-PLN-004, BR-PLN-005 | `recurrence/Recurrence.kt` |
| BR-ACC-012, BR-ACC-013, BR-ACC-014, BR-TRX-022 | `interest/Interest.kt`, `interest/PlanTerms.kt` |
| BR-ACC-015 (what a change of rate reaches) | `account/CardPlans.kt` |
| BR-ACC-029 (installments paid ahead) | `interest/Prepayment.kt` |
| BR-ACC-037, FR-ACC-034 (how a credit card charges) | `account/CardCharging.kt` |
| BR-ACC-038, BR-ACC-039, FR-ACC-037 (payments of a credit card and what its debt costs) | `account/CardBook.kt`; what happened around its last cut, `account/CardPeriods.kt` |
| BR-ACC-040, BR-ACC-041 (installments of what a credit card already owed) | `account/CardInstallments.kt` |
| BR-ACC-042 (other installments for what a credit card has in them) | `account/CardPlans.kt` |
| BR-ACC-043 (all the debt of a credit card in a new term) | `account/CardPlans.kt` |
| BR-ACC-044, BR-ACC-045 (paying a credit card whole, and how it is recorded) | `account/CardPayments.kt` |
| BR-ACC-046 (when the bank charges another amount) | `account/CardBilling.kt` |
| BR-ACC-047 (what the user says that a statement asks for) | `account/CardStatement.kt`, `account/CardBilling.kt`, `account/CardPayments.kt` |
| BR-ACC-048 (a way of charging that an amount shows) | `account/ShownCharging.kt` |
| BR-TRX-031 (what comes back to a credit card) | `account/CardRefunds.kt`, `account/CardPayments.kt` (order), `ledger/Refunds.kt` |
| BR-ACC-034 (statements of a credit card) | `account/CardCycle.kt`; what follows a change of its days, `account/CardPlans.kt` |
| BR-ACC-001 to BR-ACC-003, BR-ACC-010, BR-ACC-011, FR-ACC-003 | `account/Accounts.kt` |
| BR-ACC-018 to BR-ACC-021, BR-ACC-026, FR-CHT-003 (joint account events) | `account/JointAccounts.kt` |
| BR-ACC-004, BR-TRX-003, BR-TRX-008, BR-TRX-009, BR-TRX-010, BR-TRX-012 | `ledger/Ledger.kt` |
| BR-TRX-001 to BR-TRX-006, BR-TRX-022 to BR-TRX-024, BR-TRX-026 | `ledger/TransactionRules.kt` |
| BR-XCT-016, UI-SET-005 | `color/TextOnColor.kt` |
| Transaction types and origins (BR-DBT-002); debt movements take no category (BR-DBT-010) | `ledger/Transactions.kt` |
| BR-CUR-002, BR-CUR-005, BR-CUR-006 (rates by date, cross rates, conversion) | `currency/Currency.kt` |
| BR-BUD-001 to BR-BUD-008 | `budget/Budgets.kt` |
| BR-GOL-001 to BR-GOL-004, BR-GOL-010, FR-GOL-006 | `goal/Goals.kt` |
| BR-CPT-001, BR-CPT-003, BR-CPT-004, FR-CPT-002 | `counterparty/Counterparties.kt` |
| BR-XCT-012 (search by fragments, DEC-092) | `text/Search.kt` |
| FR-TRX-013 to FR-TRX-024: period filters, kind filter, running balance account, allowed actions (BR-TRX-017, BR-TRX-019 to BR-TRX-021) | `ledger/History.kt` |
| BR-CAT-004 to BR-CAT-006: deletion, most frequent, visibility | `category/Categories.kt` |
| BR-CAT-010, BR-XCT-015: icon catalog and its feminine versions | `icon/IconCatalog.kt` |
| BR-TAG-001, BR-TAG-002: tag name and color, deletion | `tag/Tags.kt` |
| BR-SET-004 to BR-SET-006, BR-SET-008 to BR-SET-010: appearance, month start day, app lock, email opt-out, recent sign-in (ADR-0025), series colors | `settings/Settings.kt` |
| BR-AUT-001 to BR-AUT-005, BR-AUT-011: registration fields, password policy, verification resends (DEC-097), profile photo source and stored image, crop placed by dragging (DEC-099, DEC-100), profile icons | `auth/Accounts.kt` |
| BR-DBT-003 to BR-DBT-009, FR-DBT-007 to FR-DBT-009 | `debt/Debts.kt` |
| BR-DBT-023, FR-DBT-022 | `debt/DebtReminders.kt` |
| BR-HOM-002, BR-STA-004 (period options) | `time/PeriodOptions.kt` |
| BR-STA-001 to BR-STA-003, BR-STA-010, BR-STA-012, BR-STA-013 | `statistics/Flows.kt` |
| BR-STA-004, BR-STA-011 | `statistics/Trends.kt` |
| BR-STA-015, FR-STA-004 to FR-STA-006 | `statistics/Balances.kt` |
| BR-STA-005, BR-STA-019, FR-STA-007, FR-STA-008 | `statistics/Outlook.kt` |
| BR-STA-006 to BR-STA-009 | `statistics/Credit.kt` |
| BR-STA-014 | `statistics/Gauges.kt` |
| BR-NOT-001 to BR-NOT-003, BR-NOT-005, BR-NOT-006, BR-ACC-006, BR-ACC-007, BR-PLN-006 | `notification/Notifications.kt` |
| BR-NOT-005: what still comes when nobody could show it at its moment | `notification/ReminderWindow.kt` |
| BR-NOT-006: after which changes each alert is looked at | `notification/AlertedBy.kt` |
| BR-NOT-010: the identity of a notification, the same on the server and on a phone | `notification/NotificationKeys.kt` |
| BR-NOT-011: the texts of the notifications, in English and Spanish | `notification/NotificationTexts.kt` |
| BR-NOT-012: the week that the weekly summary tells | `notification/WeeklySummary.kt` |
| BR-STK-001, BR-STK-003, BR-STK-004: the current and the best streak, special days | `streak/Streaks.kt` |
| BR-WAR-001 to BR-WAR-003 | `warranty/Warranties.kt` |
| BR-SOC-001, BR-SOC-003, BR-SOC-006, BR-SOC-007 | `social/Social.kt` |
| BR-SHR-001 to BR-SHR-004, BR-GRP-004 | `sharing/Sharing.kt` |
| BR-GRP-001, BR-GRP-003, FR-GRP-001, DEC-138 (splits, cancelling) | `group/Groups.kt` |
| FR-SHR-005 (contributions of a joint account and of a list) | `sharing/Contributions.kt` |
| BR-SHP-001, BR-SHP-002, BR-SHP-005, FR-SHP-005 (totals) | `shopping/ShoppingLists.kt` |

## Tests

Each test is named after the acceptance criterion it proves (`AC-ACC-014-02 …`) or, when a rule has no
criterion of its own, after the rule. They use the numbers of the specification unchanged. 255 tests
cover 207 acceptance criteria so far.
