# ADR-0027 — Joint accounts

- **Status:** accepted
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

Several users record transactions in one account (FR-ACC-016 to FR-ACC-021, DEC-104, DEC-105). The
offline-first design (ADR-0002) uploads each user's commands in order from an outbox and evaluates the
latest-transaction rule per account; with several authors writing offline at the same time, the
second upload would be rejected hours later. Members must see the account, its transactions and the
author's category and payment method, while each user's other data stays private (ADR-0022).

## Decision drivers

- BR-ACC-019 to BR-ACC-025, BR-TRX-009, ADR-0002, ADR-0022, NFR-PRIV.

## Options considered

### Option 1 — Online writes through dedicated endpoints, membership rows, read-only projections

- **Membership:** the common membership and invitation tables (ADR-0030) with kind `account`. The
  account keeps its `user_id` as owner; a member reads it through row level security that admits the
  owner or a current member (`app.is_account_member(account_id)`), never through the owner's id.
- **Transactions:** `transaction` gains `author_id` (null = "Deleted user"). Writes to a joint account
  go to `POST /v1/joint-accounts/{id}/transactions` (and edit and delete), not to `/v1/commands`: the
  device sends, waits for the answer and only then stores the row. The server takes, in one database
  transaction, the advisory lock of the user and then the lock of the account id in the fixed order of
  shared things (ADR-0002), applies the balance and latest-transaction rules and answers `409` with
  rule `BR-ACC-020` when another member got there first; the device then downloads the change feed.
  A transfer between a personal account and a joint account is one request that takes both locks.
- **Outflows:** an expense or a transfer out is recorded directly by any member, through the same
  endpoint and rules; nobody approves it (DEC-117). Incomes are refused (DEC-121). After commit, a
  domain event posts "<member> spent/withdrew <amount> from <account>" in the account's membership chat
  and notifies the other members with the joint account activity type (ADR-0029).
- **Category and payment method: reference, not copy.** The transaction keeps the author's
  `category_id`. Members read it through a read-only view `app.shared_category` (id, name, default
  key, icon, color) restricted to categories used by transactions of joint accounts they belong to;
  default categories are shown with their key, so each member reads them in their own language.
  Payment methods are a fixed catalog. A copy would freeze names and break translation; with a
  reference a rename by the author is seen by everyone, which is what the author meant.
- **Change feed:** the feed of a member includes the joint accounts they belong to and their
  transactions (with author, and without the author's tags), versioned like every row.
- **Per-member settings:** balance alerts move to `account_member_setting (account_id, user_id,
  min_alert, max_alert)`; the owner's alerts migrate there.
- **Statistics and budgets:** computed on the device from transactions where `author_id` is the user,
  plus the balance of every account they see (BR-ACC-023).
- **Deletion:** `app.delete_own_data()` sets `author_id`, `category_id` and `payment_method` to null on
  the user's transactions of joint accounts they do not own, hands owned ones over (ADR-0030) and
  keeps balances.
- **Pros:** no late rejections; one source of truth for order; members never see other data.
- **Cons:** joint accounts do not work offline; two write paths (outbox and online).

### Option 2 — Outbox for joint accounts too, with server-side reordering

- **Cons:** the latest-transaction rule depends on order; offline writes of two members conflict
  silently or are rejected late (DEC-104 rejects this).

## Decision

Option 1, accepted on 2026-12-08 following DEC-104 and DEC-105, with the adjustments of DEC-117 to DEC-120 (DEC-116).

## Consequences

- **Positive:** the rules of the ledger stay exact with several authors.
- **Negative / trade-offs:** connectivity needed to write; `data.sql` grows (author column, member
  settings, policies, view); the app keeps a second path that bypasses the outbox.
- **Follow-up work:** command catalog and endpoints in `architecture.md`; data model update.
