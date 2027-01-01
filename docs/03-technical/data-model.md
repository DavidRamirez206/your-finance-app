# Data model

> Logical model of the domain and its physical model in PostgreSQL (ADR-0008). The device keeps the same
> tables in Room (SQLite) for the user's own data, plus the outbox and the statistics summaries.
> Money columns end in `_minor` and hold integer cents (ADR-0003).

## 1. Logical model

```mermaid
erDiagram
    USER ||--o{ DEVICE : uses
    USER ||--o{ USER_CURRENCY : has
    USER ||--o{ ACCOUNT : owns
    USER ||--o{ CATEGORY : owns
    USER ||--o{ TAG : owns
    USER ||--o{ COUNTERPARTY : registers
    ACCOUNT ||--o{ ACCOUNT_ENTRY : "ordered ledger"
    TRANSACTION ||--|{ ACCOUNT_ENTRY : "1 leg (2 for transfers)"
    CATEGORY ||--o{ TRANSACTION : classifies
    TRANSACTION }o--o{ TAG : tagged
    COUNTERPARTY ||--o{ TRANSACTION : "payer/payee"
    ACCOUNT ||--o{ INSTALLMENT_PLAN : finances
    INSTALLMENT_PLAN ||--|{ INSTALLMENT : schedules
    USER ||--o{ DEBT : tracks
    DEBT ||--o{ DEBT_RECORD : "repaid/increased by"
    USER ||--o{ PLANNED_PAYMENT : plans
    PLANNED_PAYMENT ||--o{ OCCURRENCE : generates
    OCCURRENCE |o--o| TRANSACTION : "confirmed as"
    USER ||--o{ BUDGET : sets
    USER ||--o{ GOAL : sets
    GOAL ||--o{ ACCOUNT : "linked savings or general"
    USER ||--o{ NOTIFICATION : receives
    USER ||--o{ SHOPPING_LIST : owns
    SHOPPING_LIST ||--o{ SHOPPING_ITEM : contains
    SHOPPING_LIST ||--o{ LIST_MEMBER : "shared with"
```

**Account entries** are the heart of the integrity rules: every transaction writes one entry per account
it affects (two for a transfer), with a per-account `sequence` and the balance after it. "Latest
transaction of an account" (BR-TRX-009) is the non-deleted entry with the highest sequence; the running
balance (BR-TRX-017) is `balance_after_minor`.

## 2. Physical model (PostgreSQL)

Implemented in `src/backend/src/main/resources/db/data.sql` (schema `app`, ADR-0022). The tables below summarize it; the script is
the reference for columns and constraints.

Icon columns (`icon`, `profile_icon`) hold the stable keys of icons bundled in the app (ADR-0021).

Conventions: primary keys are UUIDs generated on the device (so offline records keep their identity);
`user_id` on every user-owned table; `version BIGINT` on every synced table, set from the global
sequence `change_seq` on each insert or update (change feed, ADR-0002); `created_at`/`updated_at`
`TIMESTAMPTZ`; `*_key` columns hold the lowercase, accent-free form used for uniqueness and search.

### Users and devices

| Table | Columns | Keys and constraints |
|---|---|---|
| `app_user` | id, firebase_uid, first_name VARCHAR(50), last_name VARCHAR(50), email VARCHAR(254), email_key, username VARCHAR(30), username_key, country CHAR(2), local_currency CHAR(3), profile_icon, profile_photo_version INT (null = no photo; the file is always `profile-photos/{id}.webp`), language, theme, dark_mode, hide_amounts, number_format, month_start_day SMALLINT, email_opt_out, small_expense_minor and small_expense_currency (both null = the suggested limit, DEC-237), time_zone, version | unique firebase_uid, email_key, username_key; month_start_day 1–31; username matches `^[a-z0-9._]{3,30}$` |
| `device` | id, user_id, push_token, clock_offset_ms, last_seen_at | — |
| `user_currency` | user_id, code CHAR(3), symbol, added_at, version | PK (user_id, code) |
| `exchange_rate` | rate_date DATE, currency CHAR(3), units_per_usd NUMERIC(24,12), source | PK (rate_date, currency); shared, not per user |

### Accounts and ledger

| Table | Columns | Keys and constraints |
|---|---|---|
| `account` | id, user_id, name VARCHAR(30), name_key, description VARCHAR(500), type, currency, color CHAR(7), initial_balance_minor BIGINT, balance_minor BIGINT, excluded_from_statistics, min_alert_enabled, min_alert_threshold_minor, max_alert_enabled, max_alert_threshold_minor, credit_limit_minor, interest_rate NUMERIC(7,4), cash_advance_rate NUMERIC(7,4), rate_type, term_months SMALLINT, cutoff_day SMALLINT, payment_day SMALLINT, installment_method, first_interest_free, advance_installments SMALLINT, abroad_installments SMALLINT, purchase_installments SMALLINT, interest_in_one, statement_on DATE, statement_more_minor BIGINT, statement_late_minor BIGINT, statement_only (BR-ACC-047; all null when nothing was said of the last statement), cycle_since DATE (since when a card has its days, BR-ACC-034; null without them), debit_card VARCHAR(30) (unused since DEC-247, always null), last_sequence BIGINT, version | unique (user_id, name_key); CHECK bounds per type (BR-ACC-004): non-debt `balance_minor >= 0`, credit card `balance_minor >= -credit_limit_minor`; credit card requires credit_limit, rate, rate_type; loan/mortgage require rate, rate_type, term 1–480 |
| `pocket` | id, user_id, account_id, name VARCHAR(30), name_key, color, icon, amount_minor, income_percent NUMERIC(5,2), version | unique (account_id, name_key); income_percent null when it takes no part of the incomes (BR-ACC-035); amount ≥ 0; the server keeps their sum at or below the balance under the lock of the account (BR-ACC-032); own rows only |
| `pocket_move` | id, user_id, pocket_id, delta_minor, amount_after_minor, recorded_at, transaction_id, income_percent NUMERIC(5,2), version | delta ≠ 0; transaction_id and income_percent only in a move made by an income, null once it is gone (BR-ACC-035); positive when money was put in; goes with its pocket |
| `goal_pocket` | user_id, goal_id, pocket_id | unique (pocket_id): one goal each (BR-GOL-009) |
| `card` | id, user_id, kind (debit, credit), name VARCHAR(30), account_id, credit_account_id, version | a debit card has name and account_id; a credit card has credit_account_id = id, written by the trigger `credit_card` of `account`, and may have account_id (BR-ACC-027, DEC-247); own rows only |
| `alert_state` | account_id, kind, armed | PK (account_id, kind) |
| `transaction` | id, user_id, author_id, type, amount_minor BIGINT, currency, account_id, source_account_id, destination_account_id, destination_amount_minor, effective_rate NUMERIC(24,12), category_id, note VARCHAR(500), note_key, counterparty_id, payment_method, warranty_months SMALLINT, warranty_product VARCHAR(30), gross_amount_minor, installments SMALLINT, origin, origin_ref, recorded_at TIMESTAMPTZ, recorded_zone, received_at TIMESTAMPTZ, local_rate NUMERIC(24,12), original_amount_minor, original_currency, prepaid_plan TEXT, occurred_on DATE, refunded_minor, interest_free, interest_in_one, debit_card_id, deleted, deleted_at, version | CHECK amount_minor 1–99,999,999,999; original amount and currency both or none, never in a transfer nor in the same currency (BR-TRX-027); occurred_on is null when it happened the day it was recorded, and `app.happened_at` gives the instant used for periods, rates and warranties (BR-TRX-030); income/expense need account and category; transfer needs both accounts, different, no category; prepaid_plan (the installments a payment ahead replaced, BR-ACC-029, one line per plan when a credit card was paid whole, BR-ACC-045) only with origin installment, debt, refund or cashback, at most 400,000 characters; origin_ref of what pays a credit card whole is the id of that payment, which has no row of its own; origin card_cashback only for an income on a credit card, without origin_ref (BR-TRX-034); refunded_minor ≤ amount and only on an expense, whose refunds are incomes with origin refund or cashback and the expense in origin_ref (BR-TRX-031); interest_free only on an expense with more than one installment (BR-TRX-032); gross ≥ amount; warranty only on expense, 1–120; installments 1–48 |
| `transaction_tag` | transaction_id, tag_id | PK (transaction_id, tag_id); at most 3 per transaction (checked in the command handler) |
| `account_entry` | account_id, sequence BIGINT, transaction_id, delta_minor BIGINT, balance_after_minor BIGINT, recorded_at, deleted | PK (account_id, sequence); index (transaction_id) |
| `installment_plan` | id, account_id, origin_transaction_id, principal_minor, installments, monthly_rate NUMERIC(14,12), method, first_interest_free, start_date, status | — |
| `installment` | plan_id, number, due_date, principal_minor, interest_minor, occurrence_id | PK (plan_id, number) |
| `account_member_setting` | account_id, user_id, min_alert_enabled, min_alert_threshold_minor, max_alert_enabled, max_alert_threshold_minor, min_armed, max_armed, version | PK (account_id, user_id); the balance alerts of a joint account member who is not its owner (FR-ACC-020) |

### Reference data

| Table | Columns | Keys and constraints |
|---|---|---|
| `category` | id, user_id, parent_id, type, both_types, name VARCHAR(30), name_key, default_key, nature, icon, visible, version | unique (user_id, type, COALESCE(parent_id, zero-uuid), name_key); parent must have no parent; `both_types` serves for income and expenses (BR-CAT-011), never on a default entry, and the subcategories follow their parent (trigger `take_family`); a default entry has no name and keeps the type and nature of the catalog (BR-CAT-007) |
| `tag` | id, user_id, name VARCHAR(30), name_key, color CHAR(7), version | unique (user_id, name_key) |
| `counterparty` | id, user_id, first_name VARCHAR(50), last_name VARCHAR(50), name_key, linked_user_id, version | linked_user_id ≠ user_id |

### Debts, planned payments, budgets, goals

| Table | Columns | Keys and constraints |
|---|---|---|
| `debt` | id, user_id, kind, source, counterparty_id, debt_account_id, account_id, currency, principal_minor, outstanding_minor, due_date, status, origin_transaction_id, overdue_notified, reminders TEXT[], remind_at TIME, remind_set_at, shared_minor, shared_transaction_id, shared_at, shared_category_id, monthly_rate, forgiven_minor, existed, version | outstanding ≥ 0; existed: owed before it was recorded, without origin_transaction_id (BR-DBT-020); due_date null without one; reminders null while the user has not chosen them, empty for none, and remind_at null for the time of the type (BR-DBT-023); monthly_rate null without interest (BR-DBT-018); forgiven_minor is not in outstanding (BR-DBT-019); the `shared_*` columns say what part of an expense the debt is (BR-GRP-006): the lender keeps the expense, the borrower its moment and category |
| `debt_due_date_change` | debt_id, previous_due_date, changed_at | — |
| `debt_record` | id, debt_id, action, account_id, amount_minor, account_amount_minor, transaction_id | — |
| `planned_payment` | id, user_id, type, name VARCHAR(30), description VARCHAR(500), category_id, account_id, amount_minor, currency, payment_method, counterparty_id, frequency, payment_date, reminder, rec_unit, rec_every SMALLINT, rec_weekdays SMALLINT (bit mask), rec_monthly_mode, rec_month_day SMALLINT, rec_ordinal SMALLINT, rec_weekday SMALLINT, rec_end, rec_until DATE, rec_count SMALLINT, installment_plan_id, name_auto, split, per_person JSONB, card_id, destination_account_id, debit_card_id, remind_at TIME, remind_set_at, version | remind_at: the time of its reminders, null for the one of the type; remind_set_at: when the reminders or their time were last set (BR-PLN-006, DEC-311); debit_card_id: the debit card that pays, null once it is removed (BR-TRX-028); type (income, expense, transfer): a transfer goes from account_id to destination_account_id and has neither category nor counterparty (BR-PLN-019); card_id: the card it is the handling fee of, unique, only on a recurring expense every month or year (BR-ACC-030); rec_every 1–99; rec_count 1–99; rec_month_day 1–31; split (equal, per_person) only on a shared fixed expense, which the members of its joint account read (FR-PLN-009); per_person maps member id to amount (BR-PLN-015); category_id is null only on a shared fixed expense passed to a new owner who has not chosen one yet, and when the joint account changes owner its shared fixed expenses move to the new owner with their occurrences (DEC-148) |
| `planned_payment_tag` | planned_payment_id, tag_id | PK; ≤ 3 |
| `occurrence` | id, planned_payment_id, due_date, state, transaction_id, principal_minor, interest_minor, insurance_minor, effective_rate, reminder_sent, version | unique (planned_payment_id, due_date); id derived from planned payment and date, rows up to a 12-month horizon (ADR-0024); effective_rate only while confirmed (BR-PLN-010); the transaction of a shared fixed expense's occurrence may belong to any member of the joint account (DEC-126), so it references the transaction by id only. The payment of a whole credit card is the transaction of several occurrences (BR-ACC-045). Every occurrence of an installment plan is created with the plan (up to 480 for a mortgage); to be reviewed if the data grows (DEC-081) |
| `budget` | id, user_id, name, description, period, start_date, end_date, amount_minor, currency, tendency_alert, exceeded_alert, version | amount 1–99,999,999,999; one-time requires start ≤ end |
| `budget_category` / `budget_account` / `budget_tag` | budget_id, ref_id | PK (budget_id, ref_id) |
| `budget_period_state` | budget_id, period_start, tendency_fired, exceeded_fired | PK (budget_id, period_start) |
| `goal` | id, user_id, name, description, target_minor, currency, manual_saved_minor, desired_date, color, icon, half_notified, reached_notified, version | `half_notified` null until it is looked at for the first time, which only notes whether it has half (BR-GOL-010) |
| `goal_account` | goal_id, account_id | PK (goal_id, account_id); unique (account_id) (BR-GOL-002) |

### Home, notifications, sharing

| Table | Columns | Keys and constraints |
|---|---|---|
| `home_card` | user_id, kind, position | PK (user_id, kind) (BR-HOM-004) |
| `card_setting` | user_id, kind, period | PK (user_id, kind); the period of a card on the home and in statistics, kept off the home (DEC-153) |
| `home_account` | user_id, account_id, position | PK (user_id, account_id); ≤ 3 per user |
| `notification` | id, user_id, type, title, body, target_type, target_id, created_at, read, dedupe_key | index (user_id, created_at desc); unique (user_id, dedupe_key) when set: a notification that a phone can also raise is written once, with the id that its key gives (BR-NOT-010) |
| `notification_preference` | user_id, type, enabled, remind_at TIME | PK (user_id, type); `remind_at` without seconds (BR-NOT-005), and only for scheduled types, checked by a trigger against `notification_type.timing` (BR-NOT-006) |
| `shopping_list` | id, owner_id, name VARCHAR(30), description VARCHAR(500), currency, version | — |
| `shopping_item` | id, list_id, name VARCHAR(50), price_minor BIGINT, quantity SMALLINT, bought, recorded, version | price 0–99,999,999,999; quantity 1–999; recorded only while bought |
| `grp` | id, owner_id, name, color, version | — |
| `grp_shared_account` | id, group_id, user_id, account_id, version | synced to the group's members; read only for other members (BR-GRP-002); never a joint account (BR-ACC-018); removed when its member leaves the group (BR-GRP-005) |
| `grp_budget`, `grp_budget_period_state` | as `budget`, per group, with the creator's month_start_day and time_zone fixed at creation (DEC-138) | FR-GRP-005 |
| `split`, `split_share` | payer, group, expense, mode; member, amount, state | shares add up to the expense at commit (BR-GRP-003) |
| `grp_activity` | group_id, actor_id, kind, target_id | FR-GRP-007 |

### Generic sharing (SHR, ADR-0030)

| Table | Columns | Keys and constraints |
|---|---|---|
| `membership` | id, kind (list, group, account, goal, shared_plan), thing_id, user_id, role (owner, member), joined_at, version | unique (kind, thing_id, user_id); one owner per thing; owner, members and pending invitations ≤ 10 (BR-SHR-002); ≤ 5 groups per user (BR-GRP-004) |
| `invitation` | id, kind, thing_id, inviter_id, invitee_id, state (pending, accepted, declined, cancelled), created_at, answered_at, version | one pending per thing and invitee; only the owner invites, only friends without a block either way (BR-SHR-001, BR-SHR-003); only a pending invitation changes, once |

- A shared thing is a row of the table its kind names (`app.share_table`: list → `shopping_list`, group →
  `grp`; the other kinds arrive with their domains). Its `owner_id` stays authoritative, and a trigger
  keeps the owner membership in step with it.
- A member joins only in the transaction that accepts their invitation (row level security). Joining
  gives every row of the thing a new version, so the new member's devices download all of it.
- Leaving (`app.leave`) hands an owner's thing to the member who joined earliest, ties by user id
  (BR-SHR-004); with nobody left, the thing is deleted. A member who leaves, or is removed, gets
  tombstones for the membership and for the thing.
- Deleting all data or the profile first calls `app.hand_over`: every pending invitation sent or received
  is cancelled and every shared thing is left as above (BR-SHR-006).
- Invitees see the invitation, never the thing: the change feed adds the thing's name to the invitation
  (`thing_name`) and the other person's public fields (`other`). Membership rows carry `member`.
- `list_member` and `grp_member` were moved into these tables by `data.sql`, once (DEC-120).

### Joint accounts and the activity of shared things (ADR-0027, DEC-137, DEC-217)

| Table | Columns | Keys and constraints |
|---|---|---|
| `conversation` | id, kind, thing_kind, thing_id, version | the activity of one shared thing (`kind` = membership); unique (thing_kind, thing_id); it goes with its thing (BR-SHR-010) |
| `conversation_member` | id, conversation_id, user_id, role, joined_at, version | no longer written (DEC-217); kept because the schema only grows |
| `chat_message` | id, conversation_id, author_id, author_name, kind (event), event (spent, withdrew, joined, left), amount_minor, currency, received_at, position, version | the entries of an activity, written only by the server (BR-SHR-010); amount and currency together; the author's name is cleared with the profile. The columns of written messages are no longer used (DEC-217) |
| `streak_day` | user_id, day, recorded_at | PK (user_id, day); the local date in the profile's zone when a real opening reached the server, kept if the zone changes (DEC-158) |
| `chat_presence` | user_id, conversation_id, instance_id, seen_at | no longer written (DEC-217) |

- An account is shared like any thing (`app.share_table`: account → `account`); its first invitation
  makes the owner its owner membership (`app.share_account`). Debt accounts and accounts shared with a
  group are refused (BR-ACC-018).
- `transaction.user_id` is the member who recorded it; `author_id` is the author shown, null for a deleted
  user (BR-ACC-024). Ledger entries belong to the account's owner. Foreign keys to accounts are by id
  alone, so a member's rows may point to a joint account, and the trigger `check_account_usable` refuses
  any account the user neither owns nor shares (`app.account_usable`).
- Members read the account, its entries and its transactions; they change only the ledger columns
  (trigger `member_update`). The view `shared_category` shows the categories of the authors of visible
  transactions, read only.
- Leaving or removal (`app.leave_thing`, `tg_membership_removed`) drops the account from the person's
  budgets, goals and home card (`app.forget_account`); a removed member's planned payments on it end
  (`app.end_planned_payments`); an account passed on takes a free name and its currency
  (`app.hand_account_over`); with one person left it is ordinary again (`app.unshare_if_alone`).
- Deleting a member's data keeps their joint transactions without category, payment method, tags or
  their own side of a transfer (`app.orphan_joint_transactions`).

### Linked debts (BR-DBT-012 to BR-DBT-014, DEC-141 to DEC-143)

| Table | Columns | Keys and constraints |
|---|---|---|
| `plan_member` | id, plan_id, user_id, source_account_id, category_id, version | unique (plan_id, user_id); the member's own settings of a shared fixed expense: the source account of their share (DEC-144) and the category remembered for paying it (DEC-145) |
| `share_payment` | id, occurrence_id, user_id, amount_minor, transaction_id, version | unique (occurrence_id, user_id); a confirmed share with its amount at that time (BR-PLN-017); read by every member of the joint account (FR-PLN-011). Shares themselves are calculated from the plan and the account's members, never stored |
| `debt_link` | id, lender_id, borrower_id, lender_debt_id, borrower_debt_id, currency, amount_minor, due_date, state (pending, accepted), version | one per lent debt; the borrower's debt only once accepted; seen by both |
| `debt_link_event` | id, link_id, kind (repayment, adjustment, due_date), author_id, amount_minor, due_date, state, borrower_record_id, version | a repayment waits for the lender (confirmed, rejected); an adjustment or a due date waits for the other (accepted, declined) |

- Each person's debt stays their own row; the steps that change the other side go through functions that
  check the user is one of the two (`app.link_outstanding`, `app.link_due_date`, `app.link_debt_outstanding`).
- A rejected repayment that cannot be deleted stays as an expense with `transaction.rejected_repayment`,
  without a category until the borrower gives it one (DEC-141).

### Shared goals (BR-GOL-005, BR-GOL-006, DEC-112)

- A shared goal is a goal of the owner of a joint savings or general account linked to that account alone. The
  account's members read the goal and its link (`app.is_shared_goal_member`); only its owner writes it.
- Joining the account sends the goal with it; leaving it, unlinking the goal or deleting it writes a
  tombstone of the goal for the members who no longer see it (`tg_goal_unlinked`).
- Reaching the target marks the goal once and answers everyone who sees it, who are all told
  (`app.reach_goal`).
- The owner of an account reads every transaction that touches it, also those of members who left
  (`app.owns_account`); the change feed sends each of them with its author's name (`author_name`), so
  contributions still read under that name.

### What a group shows (BR-GRP-002, DEC-138)

- Members read the accounts others share with the group, those accounts' transactions, and the expenses
  attached to it (`transaction.group_id`); the change feed sends an attached expense without its note.
- The change feed marks every account and transaction of another person with `access`: `joint` when it
  belongs to an account the reader uses, `group` when only a group shows it. The app keeps the first with
  its ledger and the second apart, so shared accounts never count in the reader's totals (FR-GRP-004).
- When something stops being visible to someone (an account no longer shared, an expense detached, a
  member leaving or the group deleted), `app.hide_from` writes tombstones for that person of the
  accounts and transactions they no longer see (`app.sees_account`, `app.sees_transaction`).
- Leaving a group (`app.leave_group`) stops sharing the person's accounts and cancels their shares still
  waiting for an answer; the expenses they attached stay attached, and debts already created stay
  (DEC-139). Only the group's owner writes `grp_budget`; every member reads it.
- Accepting a share (`app.accept_split_share`) creates both debts, with counterparties linked to the
  other person (`app.linked_counterparty`) and the expense's currency added when missing.
- New transactions of shared accounts, repayments of split debts, joins and departures are written to
  `grp_activity` by triggers; splits and budget alerts by the commands.

### Social (SOC)

| Table | Columns | Keys and constraints |
|---|---|---|
| `friend_request` | id, sender_id, receiver_id, state (pending, accepted, declined, cancelled), created_at, answered_at, version | one pending per pair of users (unique index on the ordered pair); seen by both; the sender's feed shows a decline as `closed` (BR-SOC-003) |
| `friendship` | id, user_low, user_high, created_at, version | user_low < user_high; unique pair; a deletion leaves a tombstone for each friend |
| `user_block` | id, blocker_id, blocked_id, version | unique pair; seen only by the blocker (BR-SOC-005) |
| `user_report` | id, reporter_id, reported_user_id, reported_username, message_id, reported_text, reason, text VARCHAR(500), reviewed_at, review_note | not synced; written by the backend, reviewed in Supabase (BR-SOC-006); survives profile deletions |
| `user_search` | user_id, searched_at | not synced; 30 searches a minute (BR-SOC-001) |

`app_user` keeps `chat_terms_version` and `chat_terms_accepted_at`, no longer used (DEC-217). Friend rows in the
change feed carry `other`: the public fields of the other user (BR-SOC-002).

### Sync support

| Table | Columns | Keys and constraints |
|---|---|---|
| `command_log` | command_id, user_id, device_id, type, received_at, outcome, reason | PK command_id (idempotency) |
| `job_run` | job, done_until | PK job; until when a scheduled job did its work (ADR-0043). Only `yfa_system` reads it |
| `tombstone` | table_name, row_id, user_id, thing_kind, thing_id, version | for rows physically removed (deleted categories, tags, budgets…) so devices remove them; read by `user_id` or, when it names a shared thing, by every member of it |

### Device-only tables (Room)

| Table | Purpose |
|---|---|
| `outbox` | position, command_id, type, payload, attempts, state, failure_reason (ADR-0002) |
| `sync_state` | last change-feed cursor, clock offset, and how much of the first download has arrived (FR-AUT-017) |
| `daily_summary` | per account and day: income, expense, transfers in/out, closing balance (ADR-0014) |
| `profile_photo_cache` | the latest downloaded profile photos and their versions |
| `raised_notification` | id, when it was raised and whether it was shown, for 60 days: what the server and the phone both tell is shown once (ADR-0044) |
| `fired_alert` | the alerts of balances, budgets and goals whose condition holds, so each crossing is told once (BR-NOT-006) |
| `notice_state` | until when the reminders were told, and up to which queued change the alerts were looked at (ADR-0044) |

## 3. How invariants are enforced

| Rule | Mechanism |
|---|---|
| BR-TRX-009 / BR-TRX-010 — only the latest of every affected account can be fully edited or deleted | The command handler locks the affected `account` rows (`SELECT … FOR UPDATE`), reads the highest non-deleted `account_entry.sequence` of each, and rejects if the transaction's entry is not that one |
| BR-ACC-004 — balance bounds | Checked in the handler on the computed `balance_after_minor`, and enforced again by the `account` CHECK constraints |
| BR-TRX-012 — edits revert then apply | In one database transaction: mark old entries deleted, write new entries with new sequences, update balances |
| Transfers are atomic | Both entries and both balance updates in the same database transaction |
| BR-TRX-013 — soft delete | `deleted = true` on the transaction and its entries; balances recomputed from the previous entry |
| BR-XCT-005 — ordered uploads | The device sends one command at a time; `command_log` makes retries idempotent |
| BR-XCT-007 — plausible offline time | Handler compares `recorded_at` with `received_at` and with the latest entry of each account |
| BR-DBT-002 — debts neutral | `origin = debt` transactions are excluded from income/expense aggregates by the statistics queries and by budget progress |
| BR-TRX-028 — "debit card" only on expenses of savings, checking and general accounts | Checked in the handler and again by `app.tg_check_transaction_rules`; it does not ask for a card registered, so what was recorded offline or before removing the card is accepted |
| BR-DBT-010 — no category or payment method on debt movements | `transaction_shape` and `transaction_payment_method` checks: category and payment method are required when `origin <> 'debt'` and null when `origin = 'debt'` |
| BR-ACC-009, BR-CAT-004, BR-TAG-002, BR-CPT-004 — no deletion in use | Foreign keys without cascade; the handler reports which references block the deletion |
| BR-GOL-002 — one goal per account | Unique constraint on `goal_account.account_id` |
| BR-HOM-004 — a card once | Primary key (user_id, kind) on `home_card` |
| NFR-DATA-001 — balance integrity | Nightly job recomputes every balance from entries and reports differences |

## 4. Retention and deletion

- Soft-deleted transactions are kept as long as the user's data exists.
- "Delete all data" and "delete profile" remove rows physically in one database transaction (ADR-0020); backups expire after 7 days during the beta (ADR-0009).
- `command_log` rows older than 90 days are purged.
- `notification` rows older than 1 year are purged.
- The profile photo file is overwritten when it changes and deleted when removed or when the profile is deleted (ADR-0020).

## Search on the device

The app searches its own database (BR-XCT-012, DEC-092): the query is split into fragments with the
shared `Search.fragments`, and each fragment becomes `like '%fragment%'` over the lowercase, accent-free
key columns (`account.nameKey`, `category.nameKey`, `counterparty.firstNameKey` and `lastNameKey`,
`tag.nameKey`, `transaction.noteKey`); a fragment matches when any field matches, and the fragments are
joined with `and`. The key of a default category follows its name in the app's language.

## Linked usernames

When a user changes the username, a trigger on `app.app_user` touches every counterparty that links
that user, so the change feed of their owners brings the new `linked_username` (FR-CPT-005).

