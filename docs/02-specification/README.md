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
| ACC | Accounts | specified | 31 / 31 | 335 | 11 | [acc-accounts.md](acc-accounts.md) |
| TRX | Transactions | specified | 34 / 34 | 142 | 12 | [trx-transactions.md](trx-transactions.md) |
| CUR | Currencies & exchange rates | specified | 7 / 7 | 23 | 2 | [cur-currencies.md](cur-currencies.md) |
| XCT | Cross-cutting | specified | 13 / 13 | 61 | 4 | [xct-cross-cutting.md](xct-cross-cutting.md) |
| CAT | Categories & subcategories | specified | 9 / 9 | 41 | 5 | [cat-categories.md](cat-categories.md) |
| TAG | Tags | specified | 5 / 5 | 16 | 1 | [tag-tags.md](tag-tags.md) |
| CPT | Counterparties | specified | 5 / 5 | 17 | 1 | [cpt-counterparties.md](cpt-counterparties.md) |
| DBT | Debts | specified | 18 / 18 | 69 | 6 | [dbt-debts.md](dbt-debts.md) |
| PLN | Planned payments & recurrence | specified | 13 / 13 | 73 | 8 | [pln-planned-payments.md](pln-planned-payments.md) |
| BUD | Budgets | specified | 8 / 8 | 27 | 4 | [bud-budgets.md](bud-budgets.md) |
| GOL | Goals | specified | 12 / 12 | 35 | 5 | [gol-goals.md](gol-goals.md) |
| STA | Statistics & reports | specified | 27 / 27 | 94 | 5 | [sta-statistics.md](sta-statistics.md) |
| HOM | Home & dashboard cards | specified | 16 / 16 | 45 | 4 | [hom-home-cards.md](hom-home-cards.md) |
| NOT | Notifications | specified | 11 / 11 | 48 | 3 | [not-notifications.md](not-notifications.md) |
| AUT | Authentication & user profile | specified | 17 / 17 | 70 | 3 | [aut-authentication.md](aut-authentication.md) |
| SET | Settings, security & privacy | specified | 11 / 11 | 38 | 2 | [set-settings.md](set-settings.md) |
| SHP | Shopping lists | specified | 10 / 10 | 28 | 3 | [shp-shopping-lists.md](shp-shopping-lists.md) |
| WAR | Warranties | specified | 4 / 4 | 8 | 0 | [war-warranties.md](war-warranties.md) |
| GRP | Group sharing | specified | 8 / 8 | 39 | 0 | [grp-group-sharing.md](grp-group-sharing.md) |
| SOC | Social: search, friends and safety | specified | 7 / 7 | 24 | 0 | [soc-social.md](soc-social.md) |
| CHT | Chat | withdrawn (DEC-217) | 0 / 0 | 0 | 0 | [cht-chat.md](cht-chat.md) |
| STK | Streaks | specified | 2 / 2 | 16 | 0 | [stk-streaks.md](stk-streaks.md) |
| SHR | Sharing: membership and invitations | specified | 6 / 6 | 29 | 0 | [shr-sharing.md](shr-sharing.md) |
| | **Total** | | **274** | **1278** | **79** | |

"Business rules still assumed" counts rules of the domain catalog whose status is `assumed`: team
proposals for details the client did not cover. Specifications also flag, under "Assumptions", the
proposals made while specifying (for example link validity periods or delivery times of reminders).

## Release note

Group sharing (GRP) is specified for a release after the core app (DEC-057).
