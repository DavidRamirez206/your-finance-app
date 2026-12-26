# Security and error handling

How the backend and the app protect data and never fail in front of the user. Every new endpoint, job
and use case follows these rules; the tests named below prove them.

Drivers: NFR-SEC-001 to NFR-SEC-005, NFR-REL-002, NFR-OBS-001, NFR-PRIV-001; ADR-0002, ADR-0010,
ADR-0011, ADR-0022, ADR-0023.

## Backend

| Concern | Control | Where | Proved by |
|---|---|---|---|
| Who calls | Every request needs a Firebase ID token, checked for revocation; job endpoints need `X-Jobs-Token`, compared in constant time; only `/health` is open | `common.security`, `common.jobs` | `ADR-0010…`, `ADR-0023…` tests |
| Whose data | Every query runs with `app.user_id` set and row level security on every table; jobs use the separate `yfa_system` role | `common.db`, `db/data.sql` | RLS tests |
| Paths | A path not in normal form (`..`, `.`, `//`, `;`, encoded separators) answers `400` before any filter decides which endpoint it is | `common.web.SecurityHeadersFilter` | `SecurityIT` |
| Size | Bodies over 1 MiB answer `413` (declared length) or `400` (while read); lists in payloads are bounded (500 ids) | `SecurityHeadersFilter`, handlers | `SecurityIT` |
| Headers | `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Content-Security-Policy: default-src 'none'`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`, `Strict-Transport-Security` | `SecurityHeadersFilter` | `SecurityIT` |
| SQL | Values always as parameters (`?`); identifiers only from the database catalog | every `JdbcClient` call | review |
| Input | The `rules` module checks every field, then the database constraints; a broken constraint becomes the rule it protects | handlers, `CommandProcessor` | per-domain tests |
| Errors | One body for every failure: `{"error": code}`; unexpected ones add a `reference` that is also in the log. Never an exception message, a stack trace or SQL | `common.web.ErrorHandling` | `SecurityIT` |
| Retry | A failure the caller cannot fix (database unreachable, deadlock, timeout, identity provider down) answers `503` with `Retry-After`; only a broken constraint rejects a command, so a device never stops its queue for a server problem | `ErrorHandling`, `CommandProcessor`, `AuthenticationFilter` | `SecurityIT` |
| Jobs | Each user, or row, of a job runs on its own: a failure is logged and skipped, the others go on, the next run tries it again | `common.jobs.isolated` | `SecurityIT` |
| Logs | Exception class and frames, rule ids, counts and ids; never messages, amounts, names, notes, emails, tokens or SQL rows (PostgreSQL quotes the row in its messages) | everywhere | `SecurityIT` |
| Secrets | From the environment only (`.env` locally, environment variables on Render); `.env`, keys and service-account files are ignored by git | `.gitignore`, `.env.example` | review |

## App

| Concern | Control | Where | Proved by |
|---|---|---|---|
| Transport | Release builds talk to `YFA_RELEASE_API_URL`, which must be `https://`: the build stops otherwise and the app refuses any other address at run time; clear text only in the debug variant | `app/build.gradle.kts`, `ApiEndpoint` | `NetworkSecurityTest` |
| Storage | SQLCipher database; its passphrase is random and encrypted with an Android Keystore key; no backups (`allowBackup=false`, extraction rules) | `DatabaseKey`, manifest | review |
| Lost key | When the Keystore loses its key, the unreadable database is removed and synced data comes back with the next download, instead of failing at every start | `DatabaseKey` | review on device |
| Components | Nothing exported except the launcher; the push service is private | manifest | review |
| Calls | A call never throws: no address, no network, a closed client or an unusable answer are a failed call, tried again later | `ApiClient` | `NetworkSecurityTest` |
| Use cases | Never throw to their caller: an unexpected error is logged by class and answered as rejection `BR-XCT-008` | `core.safely` | `TransactionUseCasesTest` |
| Sync | Background work retries with back-off instead of failing for good; a downloaded row the app cannot read is skipped and logged, never stopping later downloads | `UploadWorker`, `ChangeDownloader` | `GuardedTest`, `ChangeDownloadTest` |
| Notifications | Showing one never fails, also when the permission is withdrawn | `notifications.push` | review |
| Logs | Only exception classes and table names; never user data | `core.guarded`, `core.safely` | review |

## Messages to the user

FR-XCT-011, BR-XCT-017 (DEC-087): the user reads plain words, never a code.

- A rejection travels as data, never as text to show: the `rules` module answers a rule id
  (`RuleViolation.ruleId`); the backend answers the rule id, a message key `error.<rule id>[.<reason>]`
  and `details` with values to show (names, limits, amounts). `RuleViolation.detail` is for logs and
  tests only and is never shown.
- The app turns the message key into a string resource in English and Spanish, filling in the names the
  user gave (the account, the category, the counterparty), never identifiers. A key without a string
  falls back to a general message for its kind (invalid input, not allowed, server unreachable, not
  saved), never to the key.
- Field errors name the field and the reason: empty, too long, wrong format, out of range.
- A change saved on the device is reported as done at once; uploading happens later (ADR-0002). Only
  operations that need the server (BR-XCT-009) wait, and say so when it cannot be reached.
- `MessagesTest` (app) and `NotificationTextsTest` (backend) check every text in both languages for
  identifiers, codes, unfilled placeholders and technical names (AC-XCT-011-03).

## Pending

- Release builds: turn on R8 (shrinking and obfuscation) with its keep rules, checked on a phone with a
  release build before the beta.
- The catalog of messages for every rule id and reason is written per build step, from the social step on
  (`UserMessages` and each domain's messages in the app, with a test that every reason the code gives has a
  text of its own); the domains built before it get theirs in one review before phase 6. Their
  transitions stay in phase 6 (UI-XCT-008).
- Phase 6: every screen launches work through one handler that turns any exception into a message, and
  hides its content from screenshots and the recent-apps view while amounts are hidden or the app is
  locked (NFR-SEC-005, NFR-PRIV-003).
- Crash reporting without personal data (NFR-OBS-001, ADR-0019) once the beta starts.
