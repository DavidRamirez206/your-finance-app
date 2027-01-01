# backend

Spring Boot service (ADR-0007, ADR-0009) on Java 21. It applies the checks of the `rules` module and
then the database constraints; the schema comes only from `src/main/resources/db/data.sql`, applied to
Supabase by hand (the service never runs it).

```
./gradlew :backend:test       # integration tests; needs Docker
./gradlew :backend:bootRun   # configuration from the .env of the repository root
./gradlew :backend:bootRun --args='--spring.profiles.active=local'   # local PostgreSQL, fake sign-in
```

## Configuration

| Variable | Meaning | Default |
|---|---|---|
| `YFA_DB_URL` | JDBC URL of the PostgreSQL database | — (local profile: `jdbc:postgresql://localhost:5432/yfa`) |
| `YFA_DB_USER` | Database role of requests | `yfa_backend` |
| `YFA_DB_PASSWORD` | Its password | — |
| `YFA_SYSTEM_DB_USER` | Database role of scheduled jobs | `yfa_system` |
| `YFA_SYSTEM_DB_PASSWORD` | Its password | — |
| `GOOGLE_APPLICATION_CREDENTIALS` | Path of the Firebase service account key, when the environment has no default credentials | — |
| `YFA_JOBS_TOKEN` | Secret the scheduler sends in `X-Jobs-Token`; empty refuses every job call | — |
| `YFA_RATES_URL` | Frankfurter API, version 2 | `https://api.frankfurter.dev/v2` |
| `YFA_AUTH_MODE` | `firebase` verifies Firebase ID tokens; `fake` trusts the header `X-Test-Firebase-Uid` | `firebase` |
| `YFA_PUSH_MODE` | `fcm` sends push notifications through Firebase Cloud Messaging with the same service account; `fake` is for tests | `fcm` |
| `FIREBASE_WEB_API_KEY` | Web API key of the Firebase project, to send password recovery emails (ADR-0026) | — |
| `YFA_PHOTOS_MODE` | `supabase` keeps profile photos in Supabase Storage; `fake` is for tests | `supabase` |
| `YFA_SUPABASE_URL` | Supabase project URL, for Storage | — |
| `YFA_SUPABASE_SECRET_KEY` | Supabase secret API key (`sb_secret_…`), sent only in the `apikey` header, for Storage only | — |
| `PORT` | HTTP port | `8080` |

Copy `.env.example` to `.env` at the repository root and fill it in: `bootRun` reads that file, which is never committed.
On Cloud Run the same names are environment variables or secrets of the service. The passwords are
those given to the two roles after running `data.sql` (`docs/03-technical/database.md`); through the Supabase
pooler the user name is `<role>.<project ref>`.

`fake` authentication exists for local runs without Firebase and for the tests, which run with the
profiles `local` and `test`. The `local` profile turns it on when `YFA_AUTH_MODE` is not set. With any
set of profiles that does not include `local`, a service configured with `fake` refuses to start. At
start-up the log says which verifier is in use (`Token verifier: firebase` or `Token verifier: fake`). With `firebase`, the service uses the
application default credentials of its environment; on a developer's machine that is the key file
`GOOGLE_APPLICATION_CREDENTIALS` points to, kept outside the repository.

To use the app against a backend on the same machine, run it with the `local` profile
(`./gradlew :backend:bootRun --args='--spring.profiles.active=local'`); it listens on every interface
at `PORT`. The Android emulator reaches it at `http://10.0.2.2:8080` and a phone on the same network at
`http://<address of the machine>:8080`.

## Layout

One package per domain; inside it, one package per layer of the clean architecture. The domain layer
itself is the `rules` module (`com.yourfinanceapp.rules`): entities, calculations and checks in pure
Kotlin, shared with the app, with no dependency on Spring, the database or Firebase. Tests mirror the
domain packages.

| Layer | Package | Contents | May depend on |
|---|---|---|---|
| Domain | `com.yourfinanceapp.rules.*` (module `rules`) | Rules, validations, calculations | the Kotlin standard library only |
| Application | `com.yourfinanceapp.backend.<domain>.application` | Use cases: command handlers, scheduled work, and the ports they need (`RateProvider`, `PushSender`) | domain, `common` |
| Infrastructure | `com.yourfinanceapp.backend.<domain>.infrastructure` | Adapters: HTTP controllers, Frankfurter and BANREP, Firebase Cloud Messaging | application, domain, `common` |
| Shared infrastructure | `com.yourfinanceapp.backend.common.*` | Security, database access with row level security, the command and change-feed endpoints, the job endpoints, Firebase | domain |

Persistence goes through `JdbcClient` inside each use case, in the transaction `UserTransaction` opens
with the user set for row level security (ADR-0022): the SQL stays next to the rule it serves.

| Domain package `com.yourfinanceapp.backend.` | Contents |
|---|---|
| `common.security` | Token verification, the filter that resolves the signed-in user |
| `common.db` | `UserTransaction`: every query runs in a transaction that first sets `app.user_id` (ADR-0022). `SystemDatabase`: the `yfa_system` role, for jobs only |
| `common.web` | `Server-Time` header on every response (ADR-0004); `GET /health`; `Outcomes`: refusals as rule id and message key (BR-XCT-017) |
| `common.commands` | `POST /v1/commands`: idempotency, time check, rejections (ADR-0002) |
| `common.changes` | `GET /v1/changes`: the change feed, rows and tombstones after a cursor (ADR-0002) |
| `common.jobs` | `JobsSchedule`: the jobs the backend runs by itself, each with its timer (`Alarm`, ADR-0043). `POST /internal/jobs/hourly` and `POST /internal/jobs/daily` run them by hand (ADR-0023) |
| `common.firebase` | The Firebase Admin app shared by token verification and push delivery |
| `common.events` | `ChangesForOthers` and `ChangeNotices`: after commit, a data message tells the other affected users' devices to download (ADR-0029). `LiveSockets`: `/v1/chat/socket`, open while the app is, gets a "changed" notice through `LISTEN/NOTIFY` (ADR-0039); the path keeps its first name |
| `profile` | `POST /v1/profile` completes a registration, with password or with Google (FR-AUT-001, FR-AUT-015); `GET /v1/profile` |
| `accounts` | `CreateAccount`, `UpdateAccount`, `DeleteAccount`; minimum and maximum balance alerts, once per crossing (BR-ACC-006, BR-ACC-007) |
| `transactions` | `RecordTransaction`, `EditTransaction`, `ReclassifyTransaction`, `DeleteTransaction`; the ledger (locks, latest-transaction rule, balances) |
| `categories` | `CreateCategory`, `UpdateCategory` (FR-CAT-004, BR-CAT-003, BR-CAT-007), `SetCategoryVisibility` (hiding a category hides its subcategories, BR-CAT-006), `DeleteCategory` (BR-CAT-004) |
| `counterparties` | `CreateCounterparty`, `UpdateCounterparty`, `UnlinkCounterparty`, `DeleteCounterparty` (FR-CPT-001, FR-CPT-003, FR-CPT-004, BR-CPT-004); `PUT /v1/counterparties/{id}/link`, linking a friend (FR-CPT-005, BR-CPT-003, DEC-108) |
| `debts` | `CreateDebt`, `AddDebtRecord`, `ExtendDebtDueDate`, `SetDebtReminders` (BR-DBT-023), `DeleteDebtMovement`: debts with persons, whose movements are transactions of origin `debt` without category or payment method (FR-DBT-001 to FR-DBT-009, BR-DBT-010). Borrowing from a bank loan is a transfer from the loan account that generates its fixed-installment plan (BR-DBT-011) |
| `currencies` | `GET /v1/currencies`; `AddCurrency`, `RemoveCurrency` (FR-CUR-002, FR-CUR-003, BR-CUR-004); the rate provider (Frankfurter version 2; COP from BANREP) and the daily job that stores rates and fills `local_rate` |
| `planned` | `CreatePlannedPayment`, `UpdatePlannedPayment`, `DeletePlannedPayment`, `SkipOccurrence`, `ConfirmOccurrence` (planned payments and installments); the horizon of occurrences and its daily job (ADR-0024) |
| `installments` | Installment plans with their planned payment and one occurrence per installment (FR-ACC-014, FR-ACC-015, BR-ACC-016) |
| `notifications` | Inbox (`MarkNotificationsRead`), preferences and times (`UpdateNotificationPreferences`, `GET /v1/notification-preferences`), devices (`POST /v1/devices`), push through Firebase Cloud Messaging after commit; the scheduled notifications, at the moments the users chose (FR-PLN-006, FR-NOT-005, FR-DBT-008, FR-DBT-022, FR-WAR-003, BR-NOT-005, BR-NOT-006); one entry whoever raises it (BR-NOT-010) |
| `settings` | `UpdatePreferences`: language, local currency, appearance mode, theme, hide amounts, number format, month start day and email opt-out (BR-AUT-010); automatic names follow the language (BR-PLN-014). `POST /v1/account-deletion`: all data or the profile, only after a sign-in at most 5 minutes old (FR-SET-009, FR-SET-010, BR-SET-008, ADR-0025); the profile's Firebase user is deleted too |
| `sharing` | Invitations (`POST /v1/invitations`, answer, cancel), leaving and removing members (`DELETE /v1/memberships/…`) of every shared thing, with succession and the hand-over on deletions in the database (FR-SHR-001 to FR-SHR-003, FR-SHR-006, ADR-0030); the invitee and the inviter are notified after commit |
| `streaks` | `POST /v1/streak/opened`, `GET /v1/streak`: the personal streak, computed when read (FR-STK-001, DEC-158); an opening also answers the day that counted, so the app celebrates it once (DEC-317) |
| `social` | User search (`GET /v1/users`, 20 per page, 30 a minute), public profile (`GET /v1/users/{id}`), friend requests (send, answer, cancel), friends, blocks, reports and terms of use (FR-SOC-001 to FR-SOC-008); the receiver is notified after commit by an observer (ADR-0029, BR-NOT-008) |
| `tags` | `CreateTag`, `UpdateTag`, `DeleteTag` (FR-TAG-001, FR-TAG-003, FR-TAG-004, BR-TAG-001, BR-TAG-002); a refusal names the budgets that use the tag |

## Scheduled jobs

The backend runs them by itself while it is on, here and in the cloud (ADR-0043, ADR-0038). Nothing else has to be
configured.

| Job | When | Does |
|---|---|---|
| Reminders | on starting, and at each moment some user chose | The scheduled notifications (BR-NOT-006) whose moment came since the last run: planned payments, also the day after their date (BR-PLN-006), debts about to be due (BR-DBT-023) and overdue, warranties and the app usage reminder, which names the streak that ends that day (BR-NOT-005, BR-NOT-011). The weekly summary is told by the device alone (BR-NOT-012) |
| New day | 3 minutes after starting, and when a day begins in the time zone of some user or in UTC | The alerts of the budgets as the days pass (FR-BUD-006), the challenges that ended (FR-GOL-011) and the horizon of planned payments (ADR-0024) |
| Rates | 1 minute after starting, then every 8 hours | Exchange rates and `local_rate` of transactions (ADR-0005) |

The first two have one timer each (`Alarm`), set for the next moment there is something to do: nothing looks at
intervals. `YFA_JOBS_SCHEDULE_ENABLED=false` turns them off, and `YFA_RATES_SCHEDULE_ENABLED=false` the rates.

Two endpoints run them by hand, with everything that is due today until now. Calling them again sends nothing twice.

| Endpoint | Does |
|---|---|
| `POST /internal/jobs/hourly` | The reminders, the budgets and the challenges |
| `POST /internal/jobs/daily` | The rates and the horizon of planned payments |

Both need the header `X-Jobs-Token` with the value of `YFA_JOBS_TOKEN` (ADR-0023); without it they answer `401`.

```
export $(grep '^YFA_JOBS_TOKEN=' .env)    # from the repository root
curl -X POST -H "X-Jobs-Token: $YFA_JOBS_TOKEN" http://127.0.0.1:8080/internal/jobs/hourly
curl -X POST -H "X-Jobs-Token: $YFA_JOBS_TOKEN" http://127.0.0.1:8080/internal/jobs/daily
```

The hourly job answers `{"plannedPaymentReminders":n,"usageReminders":n}` and the daily one
`{"ratesStored":n,"datesFetched":n,"transactionsFilled":n,"occurrencesCreated":n}`.

## Tests

Integration tests start one PostgreSQL 16 container, apply `db/data.sql` twice and run the
application against it as `yfa_backend`. Each test registers its own users. Tests are named after the
acceptance criterion, rule or decision record they prove.
