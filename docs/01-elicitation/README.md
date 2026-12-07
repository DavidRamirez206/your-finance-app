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
| AUT | Authentication & user profile | specified | 15 | 16 | 2 | 0 (0) | [aut-authentication.md](domains/aut-authentication.md) |
| HOM | Home & dashboard cards | specified | 14 | 6 | 8 | 0 (0) | [hom-home-cards.md](domains/hom-home-cards.md) |
| ACC | Accounts | specified | 15 | 17 | 4 | 0 (0) | [acc-accounts.md](domains/acc-accounts.md) |
| CUR | Currencies & exchange rates | specified | 7 | 6 | 1 | 0 (0) | [cur-currencies.md](domains/cur-currencies.md) |
| TRX | Transactions | specified | 29 | 26 | 6 | 0 (0) | [trx-transactions.md](domains/trx-transactions.md) |
| CAT | Categories & subcategories | specified | 9 | 10 | 2 | 0 (0) | [cat-categories.md](domains/cat-categories.md) |
| TAG | Tags | specified | 5 | 2 | 1 | 0 (0) | [tag-tags.md](domains/tag-tags.md) |
| CPT | Counterparties | specified | 5 | 4 | 1 | 0 (0) | [cpt-counterparties.md](domains/cpt-counterparties.md) |
| DBT | Debts | specified | 9 | 9 | 1 | 0 (0) | [dbt-debts.md](domains/dbt-debts.md) |
| PLN | Planned payments & recurrence | specified | 8 | 14 | 1 | 0 (0) | [pln-planned-payments.md](domains/pln-planned-payments.md) |
| BUD | Budgets | specified | 7 | 8 | 2 | 0 (0) | [bud-budgets.md](domains/bud-budgets.md) |
| GOL | Goals | specified | 6 | 4 | 1 | 0 (0) | [gol-goals.md](domains/gol-goals.md) |
| STA | Statistics & reports | specified | 23 | 15 | 1 | 0 (0) | [sta-statistics.md](domains/sta-statistics.md) |
| NOT | Notifications | specified | 5 | 4 | 1 | 0 (0) | [not-notifications.md](domains/not-notifications.md) |
| SHP | Shopping lists | specified | 9 | 5 | 0 | 0 (0) | [shp-shopping-lists.md](domains/shp-shopping-lists.md) |
| WAR | Warranties | specified | 5 | 3 | 1 | 0 (0) | [war-warranties.md](domains/war-warranties.md) |
| GRP | Group sharing | specified | 7 | 5 | 0 | 0 (0) | [grp-group-sharing.md](domains/grp-group-sharing.md) |
| SET | Settings, security & privacy | specified | 11 | 10 | 6 | 0 (0) | [set-settings.md](domains/set-settings.md) |
| XCT | Cross-cutting | specified | 10 | 16 | 7 | 0 (0) | [xct-cross-cutting.md](domains/xct-cross-cutting.md) |
| | **Total** | | **199** | **180** | **46** | **0 (0)** | |

Status flow: `pending` → `elicited` → `clarified` → `specified` → `built` → `screens-done`.
A domain is `clarified` when it has no open blocking questions.

Every question registered during elicitation was answered on 2026-12-07 (DEC-047 to DEC-059), and every
domain is now specified in `../02-specification/`. Group sharing is planned for a release after the core
app (DEC-057). Items still marked `assumed` are team proposals for details the meeting notes do not
cover; each states its assumption.
