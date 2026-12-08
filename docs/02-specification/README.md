# Specification

Detailed, technology-agnostic specification of each domain, written from the clarified requirements in
`../01-elicitation/`. Each file covers the domain's entities, states, invariants, events, permissions
and, for every functional requirement, its flows, data and validations, acceptance criteria
(`AC-<DOM>-NNN-NN`, Given/When/Then with concrete values) and edge cases.

Amounts in examples use "1,234.56" notation; the user's number format only changes how they are shown.
The statistics specification defines a reference data set (S1) reused by the home specification.

## Domains

| Code | Domain | Status | FR specified | Acceptance criteria | Business rules still assumed | File |
|---|---|---|---|---|---|---|
| ACC | Accounts | specified | 15 / 15 | 69 | 10 | [acc-accounts.md](acc-accounts.md) |
| TRX | Transactions | specified | 29 / 29 | 100 | 9 | [trx-transactions.md](trx-transactions.md) |
| CUR | Currencies & exchange rates | specified | 7 / 7 | 17 | 2 | [cur-currencies.md](cur-currencies.md) |
| XCT | Cross-cutting | specified | 10 / 10 | 28 | 5 | [xct-cross-cutting.md](xct-cross-cutting.md) |
| CAT | Categories & subcategories | specified | 9 / 9 | 34 | 6 | [cat-categories.md](cat-categories.md) |
| TAG | Tags | specified | 5 / 5 | 14 | 1 | [tag-tags.md](tag-tags.md) |
| CPT | Counterparties | specified | 5 / 5 | 14 | 2 | [cpt-counterparties.md](cpt-counterparties.md) |
| DBT | Debts | specified | 9 / 9 | 33 | 3 | [dbt-debts.md](dbt-debts.md) |
| PLN | Planned payments & recurrence | specified | 8 / 8 | 37 | 6 | [pln-planned-payments.md](pln-planned-payments.md) |
| BUD | Budgets | specified | 7 / 7 | 22 | 4 | [bud-budgets.md](bud-budgets.md) |
| GOL | Goals | specified | 6 / 6 | 17 | 2 | [gol-goals.md](gol-goals.md) |
| STA | Statistics & reports | specified | 23 / 23 | 43 | 5 | [sta-statistics.md](sta-statistics.md) |
| HOM | Home & dashboard cards | specified | 14 / 14 | 25 | 4 | [hom-home-cards.md](hom-home-cards.md) |
| NOT | Notifications | specified | 5 / 5 | 11 | 2 | [not-notifications.md](not-notifications.md) |
| AUT | Authentication & user profile | specified | 15 / 15 | 42 | 5 | [aut-authentication.md](aut-authentication.md) |
| SET | Settings, security & privacy | specified | 11 / 11 | 30 | 5 | [set-settings.md](set-settings.md) |
| SHP | Shopping lists | specified | 9 / 9 | 22 | 2 | [shp-shopping-lists.md](shp-shopping-lists.md) |
| WAR | Warranties | specified | 4 / 4 | 8 | 0 | [war-warranties.md](war-warranties.md) |
| GRP | Group sharing | specified | 7 / 7 | 20 | 0 | [grp-group-sharing.md](grp-group-sharing.md) |
| | **Total** | | **198** | **586** | **73** | |

"Business rules still assumed" counts rules of the domain catalog whose status is `assumed`: team
proposals for details the client did not cover. Specifications also flag, under "Assumptions", the
proposals made while specifying (for example link validity periods or delivery times of reminders).

## Release note

Group sharing (GRP) is specified for a release after the core app (DEC-057).
