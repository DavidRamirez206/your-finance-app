# Requirements elicitation

Requirements extracted from the client meeting notes, organized by functional domain.

## How to read this folder

- `domains/` — functional requirements (FR) and business rules (BR) per domain.
- `screen-notes/` — presentation details, kept for the UI phase.
- `open-questions.md` — every unresolved question, with priority and audience.
- `decisions.md` — answers received and what they changed.
- `glossary.md` — the vocabulary used across all documents.
- `source-coverage.md` — which part of the meeting notes produced each item.

`SRC Lnn` refers to line *nn* of the client meeting notes ("Reunión con el cliente"), kept outside this
repository and never modified, so line references stay valid. `DEC-nnn` refers to `decisions.md`.

Statuses: `confirmed` (stated by the client or decided), `assumed` (inferred, pending confirmation),
`open` (waiting on a question), `withdrawn`.

## Domain status

| Code | Domain | Status | FR | BR | UI | Open Q (blocking) | Catalog |
|---|---|---|---|---|---|---|---|
| AUT | Authentication & user profile | built | 15 | 16 | 3 | 0 (0) | [aut-authentication.md](domains/aut-authentication.md) |
| HOM | Home & dashboard cards | specified | 14 | 6 | 8 | 0 (0) | [hom-home-cards.md](domains/hom-home-cards.md) |
| ACC | Accounts | specified | 21 | 25 | 4 | 4 (0) | [acc-accounts.md](domains/acc-accounts.md) |
| CUR | Currencies & exchange rates | built | 7 | 6 | 1 | 0 (0) | [cur-currencies.md](domains/cur-currencies.md) |
| TRX | Transactions | built | 29 | 26 | 6 | 0 (0) | [trx-transactions.md](domains/trx-transactions.md) |
| CAT | Categories & subcategories | built | 9 | 10 | 2 | 0 (0) | [cat-categories.md](domains/cat-categories.md) |
| TAG | Tags | built | 5 | 2 | 1 | 0 (0) | [tag-tags.md](domains/tag-tags.md) |
| CPT | Counterparties | specified | 5 | 4 | 1 | 0 (0) | [cpt-counterparties.md](domains/cpt-counterparties.md) |
| DBT | Debts | specified | 13 | 14 | 1 | 1 (0) | [dbt-debts.md](domains/dbt-debts.md) |
| PLN | Planned payments & recurrence | specified | 11 | 17 | 1 | 2 (0) | [pln-planned-payments.md](domains/pln-planned-payments.md) |
| BUD | Budgets | specified | 7 | 8 | 2 | 0 (0) | [bud-budgets.md](domains/bud-budgets.md) |
| GOL | Goals | specified | 8 | 6 | 1 | 0 (0) | [gol-goals.md](domains/gol-goals.md) |
| STA | Statistics & reports | specified | 23 | 15 | 1 | 0 (0) | [sta-statistics.md](domains/sta-statistics.md) |
| NOT | Notifications | specified | 6 | 8 | 2 | 0 (0) | [not-notifications.md](domains/not-notifications.md) |
| SHP | Shopping lists | specified | 9 | 5 | 0 | 0 (0) | [shp-shopping-lists.md](domains/shp-shopping-lists.md) |
| WAR | Warranties | specified | 5 | 3 | 1 | 0 (0) | [war-warranties.md](domains/war-warranties.md) |
| GRP | Group sharing | specified | 7 | 5 | 0 | 0 (0) | [grp-group-sharing.md](domains/grp-group-sharing.md) |
| SET | Settings, security & privacy | specified | 11 | 10 | 6 | 1 (0) | [set-settings.md](domains/set-settings.md) |
| XCT | Cross-cutting | specified | 12 | 17 | 8 | 0 (0) | [xct-cross-cutting.md](domains/xct-cross-cutting.md) |
| SOC | Social: search, friends and safety | specified | 8 | 7 | 0 | 0 (0) | [soc-social.md](domains/soc-social.md) |
| CHT | Chat | specified | 6 | 7 | 0 | 0 (0) | [cht-chat.md](domains/cht-chat.md) |
| STK | Streaks | specified | 2 | 3 | 0 | 0 (0) | [stk-streaks.md](domains/stk-streaks.md) |
| SHR | Sharing: membership, invitations and approvals | specified | 6 | 7 | 0 | 0 (0) | [shr-sharing.md](domains/shr-sharing.md) |
| | **Total** | | **239** | **227** | **48** | **8 (0)** | |

Status flow: `pending` → `elicited` → `clarified` → `specified` → `built` → `screens-done`.
A domain is `clarified` when it has no open blocking questions.

Every question registered during elicitation was answered on 2026-12-07 (DEC-047 to DEC-059), and every
domain is now specified in `../02-specification/`. On 2026-12-08 the product owner added sharing, social, chat and streaks
(DEC-104 to DEC-115: domains SHR, SOC, CHT and STK, and joint accounts, shared goals, linked debts and shared
fixed expenses in ACC, GOL, DBT and PLN); the questions they raise are open in `open-questions.md`. Counterparties
and debts went back from `built` to `specified` because they gained acceptance criteria without tests yet. Group sharing is planned for a release after the core
app (DEC-057). Items still marked `assumed` are team proposals for details the meeting notes do not
cover; each states its assumption.
