# Architecture

> Overview of the system's structure. Decisions behind it are in `adr/`. The backend, the rules module
> and these documents live in the backend repository; the app lives in its own repository (ADR-0016).

## 1. System context

```mermaid
flowchart LR
    user([App user])
    app[YourFinanceApp<br/>Android app]
    backend[YourFinanceApp backend<br/>Render]
    db[(PostgreSQL<br/>Supabase)]
    files[(Profile photos<br/>Supabase Storage)]
    auth[Firebase Authentication]
    fcm[Firebase Cloud Messaging]
    rates[Frankfurter<br/>exchange rates]
    sched[Scheduler]
    user --> app
    app -- sign-in, verification, recovery --> auth
    app -- commands, change feed --> backend
    backend -- verify ID tokens --> auth
    backend --> db
    backend --> files
    backend -- push --> fcm
    fcm --> app
    backend -- daily rates --> rates
    sched -- keep-warm, reminders and daily jobs --> backend
```

## 2. Containers

| Container | Responsibility | Technology | ADR |
|---|---|---|---|
| Android app | UI, local database as source of truth, outbox upload, change-feed download, statistics, app lock, bundled icons | Kotlin, Jetpack Compose, Room, WorkManager | ADR-0006, ADR-0002, ADR-0011, ADR-0014, ADR-0021 |
| Shared rules | Money, expressions, periods, recurrence, amortization, balance and latest-transaction checks, statistic formulas | Pure Kotlin library, published from the backend repository | ADR-0007, ADR-0016 |
| Backend | Command processing, change feed, profile, sharing, scheduled jobs, notifications, deletion | Kotlin, Spring Boot | ADR-0007, ADR-0009 |
| Database | Authoritative data | PostgreSQL on Supabase Free | ADR-0008, ADR-0009 |
| File storage | One profile photo per user | Supabase Storage, private bucket | ADR-0009, ADR-0020 |
| Identity | Accounts, verification, recovery | Firebase Authentication | ADR-0010 |
| Push | Delivery to devices | Firebase Cloud Messaging | ADR-0012 |
| Rates | Daily exchange rates | Frankfurter | ADR-0005 |

## 3. API

All endpoints require a Firebase ID token, except the health check. Every response carries the server
time (header `Server-Time`), used for the clock offset (ADR-0004).

| Endpoint | Purpose |
|---|---|
| `POST /v1/profile` | Complete registration: names, country, local currency; returns the generated username |
| `GET /v1/changes?since=<cursor>` | Change feed: rows of the user with `version > cursor`, plus tombstones; paginated |
| `POST /v1/commands` | One command; idempotent by `commandId`; answers `accepted` (with server-assigned sequences and versions) or `rejected` (with a rule id and message key) |
| `GET /v1/profile` | The profile; when the identity provider gives a new verified email, it replaces the stored one (BR-AUT-009) |
| `PUT /v1/profile/username` | Change the username (online only, BR-AUT-007) |
| `PUT /v1/profile/photo`, `DELETE /v1/profile/photo` | Set (overwriting the previous one) or remove the profile photo (online only) |
| `GET /v1/users/{id}/photo` | Short-lived signed link to a profile photo, for any signed-in user not blocked either way (BR-AUT-011, DEC-108) |
| `POST /v1/devices` | Register a push token and the device time zone; the zone becomes the user's, for reminders |
| `GET /v1/notification-preferences` | Every notification type with its state and, for scheduled types, its time (BR-NOT-001, BR-NOT-005, BR-NOT-006) |
| `GET /v1/currencies?ratesSince=<date>` | Currencies the app offers, the user's currencies with the local one, and the stored rates of the user's currencies from that date on (last 400 days when omitted); the device keeps them for offline conversions (FR-CUR-004) |
| `PUT /v1/counterparties/{id}/link` | Link a counterparty to a friend, by the friend's id (online only, DEC-108); anyone else gets the same answer, and the change feed shows the linked username (FR-CPT-005, BR-CPT-003) |
| `GET /v1/users?q=&page=` | User search: public fields, 20 per page, 30 per minute (FR-SOC-001). ADR-0030 |
| `GET /v1/users/{id}` | Public profile with the personal streak (FR-SOC-002, FR-STK-001). |
| `POST /v1/friend-requests`, `POST /v1/friend-requests/{id}/answer`, `DELETE /v1/friend-requests/{id}`, `DELETE /v1/friends/{id}` | Friends (FR-SOC-003 to FR-SOC-005). |
| `PUT/DELETE /v1/blocks/{userId}`, `POST /v1/reports` | Safety (FR-SOC-006, FR-SOC-007). |
| `POST /v1/invitations`, `POST /v1/invitations/{id}/answer`, `DELETE /v1/invitations/{id}` | Invite friends to any shared thing (`kind`, `thingId`, `userIds`; all or none), answer, cancel (FR-SHR-001, FR-SHR-002). Online only. ADR-0030 |
| `DELETE /v1/memberships/{kind}/{thingId}`, `DELETE /v1/memberships/{kind}/{thingId}/members/{userId}` | Leave a shared thing, with succession; the owner removes a member (FR-SHR-003, BR-SHR-004). Online only. ADR-0030 |
| `POST /v1/joint-accounts/{id}/transactions` | Online writes to a joint account, outflows included, without approval (FR-ACC-017, DEC-117): the command envelope of `/v1/commands` with `RecordTransaction`, `EditTransaction`, `ReclassifyTransaction`, `DeleteTransaction`, `ConfirmOccurrence`, `PrepayOccurrences` or `PayCard`, and for a shared fixed expense `CreatePlannedPayment`, `UpdatePlannedPayment`, `DeletePlannedPayment`, `AcceptPlanShare`, `ConfirmPlanShare` and `PaySharedOccurrence` (FR-PLN-009, FR-PLN-010, DEC-147), idempotent by `commandId`, under the account's lock; the transaction must touch the account. The same commands through `/v1/commands` are refused (BR-ACC-020). The command id is the idempotency key: a repeated id is answered with the stored outcome, accepted or rejected, and applies nothing again; the app retries with the same id for 20 seconds and never queues the change (DEC-140). Outflows are posted in the membership chat and every other member is notified and told to download. ADR-0027 |
| `PUT /v1/joint-accounts/{id}/alerts` | A member who is not the owner sets their own balance alerts on the joint account (FR-ACC-020) |
| `DELETE /v1/devices/{installationId}` | Signing out forgets this installation for the signed-in user, so its pushes stop (DEC-159) |
| `POST /v1/streak/opened`, `GET /v1/streak` | Personal streak (FR-STK-001, DEC-158): the app calls `opened` only for a real opening in the foreground, signed in and unlocked; the server records that day in the profile's time zone and answers it with the streak, so the app celebrates each day once and does not call again until the next one (DEC-317). The streak is computed when read, by the server's clock. `GET /v1/users/{id}` carries `currentStreak` and `bestStreak` |
| `GET /v1/chat/socket` (WebSocket) | The live connection of an open app (ADR-0039), signed in with the `Authorization` header; the device sends `ping` every 30 seconds. After a change commits, the server sends a notice without data and the device downloads the change feed. The path keeps its first name for the versions already installed; there is no chat (DEC-217) |
| `POST /v1/password-recovery` | Without a session: asks Firebase to send the recovery email only to accounts with a password; always `204` (ADR-0026) |
| `POST /v1/account-deletion` | Delete all data or the profile (online only; a sign-in at most 5 minutes old, ADR-0025) |
| `POST /internal/jobs/hourly`, `POST /internal/jobs/daily` | Scheduled jobs, run by hand; only with the token of ADR-0023. The backend runs them by itself (ADR-0043) |
| `GET /health` | Health check and keep-warm call every 10 minutes (ADR-0009) |

### Command catalog

| Command | Covers |
|---|---|
| `CreateAccount`, `UpdateAccount`, `DeleteAccount` | FR-ACC-001, FR-ACC-009, FR-ACC-010; on a joint account only the owner updates or deletes it (BR-SHR-001), under the account's lock, and members are told of a deletion (FR-ACC-021) |
| `SetCardCharging` | FR-ACC-033, FR-ACC-034, FR-ACC-044. How a credit card charges what is paid in installments; `pendingToo` also charges again what is pending (BR-ACC-037) |
| `PayCard` | FR-ACC-042. A credit card is paid whole, and what is beyond what it asks for lowers its debt (BR-ACC-044, BR-ACC-045) |
| `SayCardStatement` | FR-ACC-043. What the last closed statement of a credit card asks for, or what was calculated again (BR-ACC-047) |
| `RecordTransaction` (income, expense, transfer, cash advance) | FR-TRX-001 to FR-TRX-003, FR-TRX-028, FR-TRX-029 |
| `EditTransaction` (full), `ReclassifyTransaction` (note, category, tags) | FR-TRX-025, FR-TRX-026 |
| `DeleteTransaction` | FR-TRX-027 |
| `UnlinkCounterparty` | CPT. Removes the link to a user; works offline |
| `Create/Update/Delete` Category, Tag, Counterparty; `SetCategoryVisibility` | CAT, TAG, CPT. `UpdateCategory` carries no name for a default category (BR-CAT-007). A counterparty is in use only by references that are not deleted (DEC-093) |
| `CreateDebt`, `AddDebtRecord`, `ExtendDebtDueDate`, `SetDebtReminders`, `DeleteDebtMovement` | DBT. `SetDebtReminders` says when the debt is reminded before its due date (FR-DBT-022), which changes no money and, in a linked debt, is of each person. Debt movements are changed only through these commands; `ReclassifyTransaction` changes their note and tags. `CreateDebt` with `linked` offers a lent debt to the friend its counterparty is linked to (FR-DBT-010); in a linked debt only the borrower records repayments, nothing increases it and its movements are not deleted (Q-DBT-005) |
| `AnswerLinkedDebt`, `AnswerLinkedRepayment`, `ProposeLinkedChange`, `AnswerLinkedChange` | FR-DBT-011 to FR-DBT-013. The friend accepts a linked debt into one of their accounts (any currency, DEC-143) or declines it; the lender confirms a repayment into one of their accounts or rejects it; either proposes an adjustment of the amount or a new due date, which the other answers (DEC-142). What changes the other person's own accounts (a declined debt, DEC-124; a rejected repayment, DEC-141) runs in that person's transaction after commit. Online only (BR-XCT-009) |
| `Create/Update/Delete PlannedPayment`, `ConfirmOccurrence`, `SkipOccurrence`, `PrepayOccurrences` | PLN |
| `CreateBudget`, `UpdateBudget`, `DeleteBudget` | BUD. The payload carries the budget's data and its scope (`categoryIds`, `accountIds`, `tagIds`); the change feed sends the scope with the budget. Its alerts are evaluated after every command that changes transactions, and every hour for the projection (FR-BUD-006); saving a budget only records where it stands, without notifying (BR-BUD-008). Only the user's own transactions count (BR-ACC-023) |
| `CreateGoal`, `UpdateGoal`, `DeleteGoal` | GOL. The payload carries the goal's data and its linked savings and general accounts (`accountIds`); the change feed sends them with the goal. After every command that changes balances, a goal that reaches its target notifies once (FR-GOL-006). A goal linked to a joint account is a shared goal: the command takes the account's lock, only the owner changes or deletes it, the other members are told of each change, and reaching it notifies every member (BR-GOL-005, BR-GOL-006) |
| `AddCurrency`, `RemoveCurrency` | FR-CUR-002, FR-CUR-003 (online only: adding loads the currency's rate) |
| `UpdatePreferences` (language, local currency); `SetHomeCards` (the movable cards in order), `SetHomeAccounts` (1 to 3 own accounts of the accounts card) and `SetCardPeriod` (one period per card, on the home and in statistics, DEC-153); the profile row of the change feed carries `home_cards`, `home_accounts` and `card_periods` | SET, FR-CUR-007, HOM, FR-STA-023 |
| `UpdateProfile` (names, country, profile icon) | FR-AUT-008, FR-AUT-010, FR-AUT-012 |
| `UpdateNotificationPreferences` (types on or off, reminder times), `MarkNotificationsRead` | FR-NOT-001, FR-NOT-003, BR-NOT-005 |
| `CreateShoppingList` (with its items), `UpdateShoppingList`, `DeleteShoppingList`; `AddShoppingItem`, `UpdateShoppingItem`, `CheckShoppingItem`, `RemoveShoppingItem` | SHP. Item commands carry `listId`; every one of them takes the list's lock after the user's (ADR-0030). Only the owner changes or deletes the list; the owner and the members change items (BR-SHP-002). Removing an item already removed is accepted, so two members removing it offline do not stop each other's queue |
| `CreateGroup`, `UpdateGroup`, `DeleteGroup`; `ShareAccountWithGroup`, `StopSharingAccount`; `AttachExpenseToGroup`; `SaveGroupBudget`, `DeleteGroupBudget`; `ProposeSplit`, `AnswerSplitShare`, `CancelSplit` | GRP. Every command names its group (`id` or `groupId`) and takes the group's lock after the user's (ADR-0030). Only the owner renames or deletes the group (BR-GRP-001); the owner also keeps the group's budgets (DEC-139); every member shares their own accounts, attaches their own expenses (`groupId` null detaches) and splits their own expenses. Accepting a share carries the member's `accountId`, `dueDate` and the ids of both debts (DEC-138). Group budget alerts are evaluated when an expense is attached and when a budget is saved |

Every command carries `commandId`, `recordedAt`, `recordedZone` and the data of the change; the
handler runs the same `rules` checks as the device.

### Command contract

Request of `POST /v1/commands`:

```json
{
  "commandId": "5b0c…",
  "type": "CreateAccount",
  "recordedAt": "2026-03-10T15:04:05Z",
  "recordedZone": "America/Bogota",
  "deviceId": "9f1e…",
  "payload": { }
}
```

| Answer | Body |
|---|---|
| `200` | `{"outcome": "accepted", "result": {…}}` with what the server assigned (versions, sequences). A retry of a command already accepted answers `{"outcome": "accepted", "replayed": true}`; the device then reads the data from the change feed |
| `422` | `{"outcome": "rejected", "ruleId": "BR-ACC-001", "messageKey": "error.br_acc_001.duplicate", "details": {…}}`. `messageKey` is `error.<rule id>` plus an optional reason; `details` carry data to show (for example what references an account). A retry gets the same rule and key, so after a rejection the app sends the change again under a new command id; after a technical failure it keeps the same id. A rejected recording still in the queue is corrected in place: the correction replaces its payload and drops the queued edits that followed it (BR-XCT-005) |
| `400` | `{"error": "malformed_command"}`: unknown type or a payload that does not fit it |
| `401` / `403` | `{"error": "unauthenticated"}` / `{"error": "profile_required"}` (signed in, registration not completed) / `{"error": "email_not_verified"}` (a password account whose email is not verified yet, BR-AUT-006) |

A command whose `recordedAt` is more than 2 minutes after its receipt is rejected with `BR-XCT-007`.
So is a command that records a transaction with a `recordedAt` earlier than the latest transaction
stored for any account it affects (`error.br_xct_007.before_latest`, `details.accountId`); the check
runs under the account locks, so the order of arrival (`sequence`) is the order by time of BR-TRX-009,
and equal times keep the order of arrival.
A change stopped by a rule against the server's data that has no rule of its own (for example an item
that no longer exists) is rejected with `BR-XCT-008`.

Account commands carry the whole account as the user left it:

| Command | Payload |
|---|---|
| `CreateAccount`, `UpdateAccount` | `id`, `name`, `description`, `type`, `currency`, `color`, `initialBalanceMinor`, `excludedFromStatistics`, `minAlertEnabled`, `minAlertThresholdMinor`, `maxAlertEnabled`, `maxAlertThresholdMinor`, `creditLimitMinor`, `interestRate`, `rateType`, `termMonths`; result `version` |
| `DeleteAccount` | `id` |
| `RecordTransaction`, `EditTransaction` | `id`, `type` (`income`, `expense`, `transfer`), `amountMinor`, `accountId` (income, expense), `sourceAccountId`, `destinationAccountId`, `destinationAmountMinor` (transfer between currencies), `categoryId`, `note`, `tagIds`, `counterpartyId`, `paymentMethod`, `warrantyMonths`, `warrantyProduct`, `grossAmountMinor`, `installments`; result `version` and `balances` (`accountId`, `balanceMinor`) |
| `ReclassifyTransaction` | `id`, `note`, `categoryId`, `tagIds`; result `version` |
| `DeleteTransaction` | `id`; result `version` and `balances` |

Transaction commands:

- The transaction takes the currency of its account (the source account for a transfer) and the
  `recordedAt` of its command; `EditTransaction` never changes that time.
- A cash advance is a `transfer` whose source is a credit card (DEC-077); there is no type of its own.
- A rejection by `BR-ACC-004` carries `details.accountId` and `details.availableMinor`.
- With `installments` greater than 1 the server creates the installment plan and its installments, at the
  card's rate and charged as the card does at that moment (BR-ACC-013, BR-ACC-037). The plan id is the name-based UUID of
  `installment-plan:<transaction id>`, so a device can compute it. Editing the transaction replaces the
  plan; deleting it leaves the plan `cancelled`.
- `EditTransaction` and `DeleteTransaction` accept only transactions recorded by the user; those created
  by debts, planned payments or installments are changed through the commands of those features and are
  rejected here with `BR-XCT-008` (`derived`).
- `local_rate` is the rate to the local currency of the latest stored date not after the transaction's
  date, or null while the rates of that date are not known; the daily job fills it later (section 4.4). An
  amount typed in the local currency (`original_amount_minor`, `original_currency`) keeps instead the rate
  that gives back exactly what was typed (BR-CUR-002, BR-TRX-027).
- What is recorded in the account is computed by the device with its stored rate and sent with what was
  typed: the user confirmed that amount, so the server checks its bounds and never replaces it.
- `UpdatePreferences` with another `localCurrency`, one of the user's, gives every transaction its rate to
  the new currency in the same transaction; the ones whose rates are not stored are asked to the provider
  right after the commit, and by the daily job if that fails (FR-CUR-007).

Amounts are integer minor units (ADR-0003); codes are those of the database catalogs (`savings`,
`credit_card`, `namv`…).

## 4. Key flows

### 4.1 Record an expense (offline, then upload)

```mermaid
sequenceDiagram
    participant U as User
    participant A as App (Room)
    participant W as Upload worker
    participant B as Backend
    participant D as PostgreSQL
    U->>A: confirm expense
    A->>A: rules: validate, bounds, recordedAt = now + offset
    A->>A: one local transaction: transaction, entry, balance, outbox row
    A-->>U: shown as pending
    Note over W: connectivity returns
    W->>B: POST /v1/commands (outbox head)
    B->>D: BEGIN; lock account; check latest sequence, bounds, recordedAt
    B->>D: insert transaction + entry (sequence n+1), update balance, command_log
    B->>D: COMMIT
    B-->>W: accepted (sequence, version)
    W->>A: mark synced; remove outbox row; next command
```

On `rejected`, the worker stops, marks the command failed with its reason and notifies the user
(FR-XCT-007); later commands wait (BR-XCT-005).

### 4.2 Delete the latest transaction of a transfer

```mermaid
sequenceDiagram
    participant A as App
    participant B as Backend
    participant D as PostgreSQL
    A->>B: DeleteTransaction(id)
    B->>D: BEGIN; lock both accounts
    B->>D: is the transfer's entry the highest non-deleted sequence in both?
    alt yes
        B->>D: mark transaction and both entries deleted; restore both balances
        B->>D: COMMIT
        B-->>A: accepted
    else no
        B->>D: ROLLBACK
        B-->>A: rejected (BR-TRX-010)
    end
```

### 4.3 Confirm an installment

The app sends `ConfirmOccurrence` with the paying account. The backend, in one database transaction,
records the transfer of the principal to the card or loan and the interest expense in "Loans,
interest", marks the occurrence confirmed and, if it was the last one, completes the plan (BR-ACC-016).

A plan has one planned payment (`installment_plan_id`) and one occurrence per installment, carrying its
principal and interest; all occurrences are created with the plan, also for long terms. The ids of
the plan, its planned payment and its occurrences are derived from the origin (the purchase, or the
account for a loan or mortgage), so a device knows them before uploading. The payload of
For an installment, `ConfirmOccurrence` is `{occurrenceId, payingAccountId, transferId, interestId}`, plus
`paidPrincipalMinor` and `paidInterestMinor` when the paying account has another currency (BR-PLN-010); both transactions
have origin `installment` and the occurrence as `origin_ref`. The plan of a loan or mortgage is
recalculated while the account has no transactions and removed with the account.

Deleting either transaction of a confirmed installment (`DeleteTransaction`) deletes both and returns
the occurrence to pending, when together they are the latest of every account they affect (BR-PLN-013).
The device creates the same planned payment and occurrences offline, with the same ids, and the
server's rows replace them on download.

Installments are paid ahead with `PrepayOccurrences` `{plannedPaymentId, transactionId, payingAccountId, amountMinor,
mode, paidMinor?}` (BR-ACC-029), where `mode` is `fewer` or `lower` and `paidMinor` is what leaves an account in
another currency. The transfer has origin `installment` without `origin_ref`; for a bank loan it is a debt record. The
occurrences replaced are kept as text in `transaction.prepaid_plan`, and `DeleteTransaction` or `DeleteDebtMovement`
restores them. The planned payment of a plan travels in the change feed with `plan_rate`, `plan_method` and
`plan_first_interest_free`, so the device calculates the same offline.

A credit card is paid whole with `PayCard` `{id, accountId, payingAccountId, amountMinor, askedMinor, mode?, first?,
moreInterestMinor?, lateInterestMinor?, interestOnly?, paidTransferMinor?, paidInterestMinor?}` (BR-ACC-044,
BR-ACC-045). `askedMinor` is the minimum payment that the user saw: when the server has another one, the command is
refused with the reason `changed`. `first` is the planned payment that goes down before the others, or `rest` for what
has no installments. When the bank charged another amount (BR-ACC-046), `moreInterestMinor` is how much more interest it
was, below 0 when it was less, `lateInterestMinor`, how much late interest, and `interestOnly`, the planned payment of
which only the interest was charged, or `all`; without any of the three, the card is paid as it asks. The last two are
what leaves an account in another currency, for the card and for all the interest. It records at most four transactions,
in this order: the transfer to the card, the interest on the account that pays, the late interest and the interest on
the card, when what it had in favor pays it. Their ids are derived from `id` (`CardPaymentIds`), and all have origin
`installment` and `id` as `origin_ref`. The first one recorded is that of every occurrence paid, and keeps in
`prepaid_plan` the plans that were lowered, one per line, and in another one, with the id of the card and no
installments, what it put in the card besides the principal of its installments. A line that ends in `|unpaid` has what
was missing of the last installments that it paid, with their date. One that ends in `|billed` has what was calculated of
the installments it paid for which the bank charged another amount; their occurrences have what was charged. One that
ends in `|said` has the interest and the late interest that it paid of what the user had said of the statement.
`DeleteTransaction` of any of them deletes them all, and the plans return as they were.

Money that comes back of an expense is recorded with `RefundExpense` `{id, expenseId, amountMinor, cashback}`
(BR-TRX-031). On a credit card it lowers the plans that the rules say from what the card owes before it, and its
transaction keeps them in `prepaid_plan`, one per line, as a payment of the card does. What is more than all that was
left of them lowered no installment; when that does not tell it, another line has how much, with the id of the card and
no installments.

What a credit card asks for on each date (BR-ACC-038) is not stored: both sides calculate it with `CardBook`, from the
balance, the pending occurrences and what happened in two periods, between the last two cuts and since the last one: what
was charged without installments, what entered the card, what was put in installments without being one purchase and what
its payments left missing. For the third one, the planned payment of a plan travels with
`plan_start_on` and `plan_principal_minor`, the day on which something was put in installments and how much.
`account.cycle_since` is the day since when the card has its days: no statement whose payment day was before it is late.

What the statement of a credit card asks for is said with `SayCardStatement` `{id, askedMinor, moreInterestMinor?,
lateInterestMinor?, interestOnly?}` (BR-ACC-047), where `askedMinor` is the minimum payment that was calculated, without
anything said before, and none of the last three returns to it. The account keeps it as a difference in `statement_on`,
the day that payment is due, `statement_more_minor`, `statement_late_minor` and `statement_only`. A payment does not
change these columns: what is left of them is what was said less the `|said` lines of that day, so deleting the payment
needs nothing else. With another day of payment, because another statement closed or the days of the card changed, they
say nothing. Both sides calculate it with `CardStatement`.

How a credit card charges is written with `SetCardCharging` `{id, method?, firstInterestFree, advanceInstallments?,
abroadInstallments?, purchaseInstallments?, interestInOne, pendingToo}` (BR-ACC-037), always whole; `method` is
`fixed_installment`, `constant_principal` or absent while the user has not said it. `CreateAccount` and `UpdateAccount`
do not carry it, so a version of the app that does not know it changes nothing. With `pendingToo` the pending
occurrences of each plan with interest, and those kept in `transaction.prepaid_plan`, are calculated again on the same
dates. An installment can have only interest (BR-ACC-029): confirming it records the expense and no transfer.

Cards are written with `CreateCard`, `UpdateCard` `{id, name, accountId}` and `DeleteCard` `{id}` (BR-ACC-027). The card
of a credit card is created and deleted by the database with its account, under the same id, and only its `accountId`
is updated. The handling fee is a planned payment sent with `cardId` (BR-ACC-030): `UpdateCard` moves it to the new
account of a debit card, and paying what is owed is one `ConfirmOccurrence` for each charge (BR-ACC-031).

Any other planned payment is confirmed with `{occurrenceId, transactionId, amountMinor?}`: the backend
records an income or expense with origin `planned_payment` and the occurrence as `origin_ref`; the
amount is required when the account's currency differs from the planned one, and the occurrence keeps
the rate it implies (BR-PLN-010). Deleting that transaction returns the occurrence to pending.
Occurrences of planned payments exist up to a 12-month horizon, with ids derived from the planned
payment and the date, so device and server create the same rows (ADR-0024).

### 4.4 Scheduled jobs and notifications

The backend runs its own jobs (`JobsSchedule`, ADR-0043): the scheduled notifications at the moments the users chose, the
budgets, the challenges and the horizon of planned payments when a day begins, and the rates every 8 hours (ADR-0038).
The first two have one timer each, set for the next moment there is something to do. Nothing outside has to call it. `POST /internal/jobs/hourly` and `POST /internal/jobs/daily` run them by hand, with the token
of ADR-0023 (see the backend README).

`RemindersJob` sends the scheduled notifications (BR-NOT-006) whose moment came since the last run, which is kept in
`app.job_run`, and says which is the next one. For each user it takes the days in their time zone (from the latest registered device,
`POST /v1/devices`) and sends what comes at that moment: the planned-payment reminders (FR-PLN-006) at the time of the
planned payment or of the type (BR-NOT-005), also the day after for what is still pending (BR-PLN-006); the debts, and the installments of
a bank loan, about to be due (FR-DBT-022), at the time of the debt or of the type; and at the time of their types the overdue debts (FR-DBT-008),
the warranties (FR-WAR-003) and the app usage reminder when the user recorded no transaction that day (FR-NOT-005), which
names the streak when it ends that day (BR-NOT-011).

A notification that a phone also raises has a key of what it tells (`NotificationKeys`, BR-NOT-010): kind, day and
item, or the command that caused it. Its id is made from the user and that key, so the server and every phone write
the same entry, and one that is already there is neither written nor pushed again.

Event notifications (balance alerts, budget alerts, goals, sharing) are raised when the change that
crosses their condition is processed, once per crossing; turning one on while its condition holds
leaves it fired without notifying (BR-ACC-006, BR-BUD-008). The unsynced-transactions notification is
raised by the device itself when an upload stops (FR-XCT-007). Every notification is written to the
inbox and, after the transaction commits, pushed through Firebase Cloud Messaging to every device of
the user (ADR-0012); a type turned off produces neither (BR-NOT-002). A push is a high-priority data message with its
texts, which the app shows; a reminder that only makes sense today carries the end of the day as its limit.

The phone raises the reminders and the alerts of the user's own money by itself, with or without a connection (ADR-0044,
FR-NOT-009). `NoticeWatch` listens to the local tables, the preferences and what the phone allows: after a change it looks
at the alerts (`MoneyAlerts`) and sets one alarm for the next reminder (`Reminders`, `SystemReminderAlarm`). The alarm, a
restart of the phone, a new clock or time zone and a change of the permission arrive at `ReminderReceiver`. Everything that
is shown goes through `NoticeBoard`, which writes the inbox entry and remembers its id, so what the server and the phone
both tell is shown once, and until when a reminder is postponed (BR-NOT-013). The weekly summary (`WeeklySummary`, FR-NOT-011)
is raised only there, with the figures of the statistics of the phone.

Changes that other users see (ADR-0029, FR-XCT-012): a service publishes a domain event; events that
implement `ChangesForOthers` name the affected users, never the author. After the transaction commits,
`ChangeNotices` sends each of them one FCM data message `{"type":"changes"}` without text, normal
priority, `collapse_key` = the user's id, valid for 12 hours. It is not a notification: no preference
stops it and nothing reaches the inbox (BR-NOT-008). The app answers it with its usual download; it also
downloads when opened, after uploading its outbox and every 12 hours, and never polls. Today the social
events use it (requests sent, answered or cancelled, friendships ended, blocks, public profile changes,
deleted profiles); sharing and joint accounts join with their domains. A notice lost because the
instance stopped right after the commit is repaired by the next opening or the 12-hour sync.

The rates step runs as `yfa_system` and (1) stores the latest rates of every currency some user has, against USD,
under the day the provider published them; (2) for transactions whose `local_rate` is empty, asks the
provider for the rates in force on their date when that date has none stored (up to 5 days one by one,
more in one question for the whole time between them), and sets `local_rate`
to the rate of that date (BR-CUR-002). Filling a rate changes the transaction's version, so devices
download it. A transaction whose date the provider cannot answer stays waiting for the next run.

### 4.5 Download changes

After each upload batch and on app start, the app calls `GET /v1/changes?since=<cursor>` until empty,
applies rows whose ids are not pending in the outbox, removes tombstoned rows, rebuilds the affected
daily summaries (ADR-0014) and stores the new cursor.

The answer is `{changes: [{table, version, row}], tombstones: [{table, id, version}], cursor, more}`.
`row` carries the columns of its table as the database names them; a transaction also carries
`tag_ids`. A page holds up to `limit` items (default 500, maximum 1,000) in version order and `more`
says whether to ask again with the returned `cursor`. Row level security decides what a user receives.
With `count=true` the answer also carries `remaining`, the items that come after the page, and the first
page (`since=0`) carries the row of the user too, wherever its version puts it; it comes again in its place.

The app asks for pages of 1,000 and asks for the next one while it writes the one before. The first time
an account is used on a phone it counts the items too, keeps in `sync_state` how many there are and how
many are written, and shows nothing of the account until all of them are, or until the user goes in with a
part because the server does not answer (FR-AUT-017). It tells so from the first page, which brings whose
data it is, their language and their mode. One synchronization runs at a time: what asks for one
meanwhile does not cut it, another follows it.
So that a version committed late is never skipped, writers are serialized with transaction-scoped
advisory locks: one per user and, for rows of shopping lists and groups, one per list or group, taken
in a fixed order (the user, then lists and groups by id). The feed waits for the same locks before it
reads (ADR-0002, implementation notes).

When the user discards a change the server rejected (BR-XCT-005), the app removes at once what only
that device had (a transaction that was never accepted, with its effect on the balance; an account
that was never created) and, as soon as the outbox is empty, downloads everything again from cursor
0 and drops whatever the server did not send.

### 4.6 Change the profile photo

The app crops and resizes the photo to 512 × 512 WebP and sends it to `PUT /v1/profile/photo`. The
backend checks type and size, writes it to `profile-photos/{userId}.webp` in Supabase Storage,
overwriting the previous file, and increments `profile_photo_version`. The user's other devices see
the new version in the change feed and download the photo through a signed link (ADR-0020).

### 4.7 Open the app

What the user looks at comes first. While the frame of the first screen is drawn, the local database opens
with its key (ADR-0046) and the home reads its data, each table once however many figures use it. The icon
stays until the home is whole, at most 1.5 s, and the figures rise as it leaves (DEC-322).

Only when they are in their places, or 5 s after the first screen begins to come, the app does the rest: one
synchronization, the reminders and alerts of the phone (ADR-0044), the planned payments up to the horizon
(ADR-0024), the live socket (ADR-0039), the sounds (ADR-0034) and the closed side menu. The day of the streak
is the exception: it counts from the moment the app is opened (DEC-158). A process the phone starts without a
screen, for an alarm or a push, waits for none of this.

The app carries a start-up profile, the code that runs in all that, so the phone compiles it when the app is
installed and the first opening is as fast as the next ones (NFR-PERF-001).

## 5. Cross-cutting concerns

- **Authentication and sessions:** Firebase ID tokens on every call; several devices per user (FR-AUT-013); deleting the profile revokes every token.
- **Authorization and sharing:** every query is scoped by `user_id`; shared things check membership and role in `app.membership` (BR-SHP-002, ADR-0030).
- **Internationalization and formats:** ADR-0013; notifications rendered in the user's language.
- **Errors:** business rejections carry the rule id (for example `BR-ACC-004`) and a message key translated on the device.
- **Logging and monitoring:** ADR-0019; no personal data in logs.
- **Security and privacy:** TLS only; no card data (CON-005); usernames resolved by exact match only and rate-limited (NFR-PRIV-002); app lock and encrypted local database (ADR-0011).
