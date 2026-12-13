# Test plan of the beta sweep

A manual sweep of the whole app before the beta, on two devices against the local test server (README,
"Local test server"): a phone with user **A** and Waydroid with user **B**. It runs once the screens exist
(phase 6); until then only signing in, syncing and pushes can be tried, from the debug page.

Mark each line ✅, ❌ (with what happened) or — (not applicable). A ❌ is reported with the device, the time,
and the last lines of `scripts/test-server.sh logs`.

## Setup

- [ ] `data.sql` of the backend commit under test run in Supabase; server and tunnel up (`test-server.sh status`).
- [ ] Crontab jobs active; `jobs.log` shows `HTTP 200` for the last hourly run.
- [ ] Debug build of the matching app commit installed on both devices; notifications allowed.
- [ ] A and B registered with email and password, emails verified; B also tries signing in with Google.

## By domain

| Domain | Checks |
|---|---|
| AUT | Register, verify, sign in, wrong password (same answer as unknown email), password recovery, change names, username, email (signs out everywhere), country, icon, photo (crop in the circle), sign out with changes waiting (warning) |
| CUR | Local currency; add USD; rate of the day; a transaction in USD shows its local value |
| ACC | Create every type; initial balance; minimum and maximum alerts; exclude from statistics; credit card with limit; loan with rate and term (its installments appear) |
| TRX | Income, expense, transfer, cross-currency transfer; only the latest can be fully edited or deleted; older ones only note, category and tags; history filters and search by fragments; warranty with product |
| CAT, TAG, CPT | Create, hide (subcategories hide too), rename, delete one in use (refused), search |
| DBT | Lend and borrow with a person; repay; increase; extend due date; overdue notice at its time |
| PLN | One-time and recurring planned payments; reminder; confirm (becomes a transaction), skip; installments of the card |
| BUD, GOL | Budget with alerts (trend, exceeded); goal on savings accounts, progress, reached |
| STA, HOM | Each statistics card; period per card kept between home and statistics; add, remove and reorder home cards; accounts card |
| NOT | Inbox, mark read, preferences per type and time; push with the app in the background |
| SET | Theme, dark mode, hide amounts, number format, month start day, language; PIN and fingerprint lock; switching any of them never closes the app |
| WAR | Warranty list; reminder 30 days before at 09:00 |

## Between A and B

| Area | Checks |
|---|---|
| Friends | A searches B, sends a request; B gets the push and accepts; A sees B's public profile with B's streak; block and unblock; report |
| Chat one to one | A writes, B gets it live with the chat open and as one push per chat in the background; edit and delete within 15 minutes; after 15 minutes refused; chat streak when both write the same day; ending the friendship makes it read only |
| Group chat | A creates a group with B; B is told; manager renames, adds, removes; A leaves and B manages |
| Shopping lists | A shares a list with B; both add and check items; contributions; B leaves |
| Groups | Group with an attached expense split between A and B; B accepts the share (a debt appears); group budget by its owner; alerts to both |
| Joint accounts | A invites B to an account; B records an expense (A is notified); outflows in the membership chat; B leaves; owner hand-over |
| Shared goals | Goal on the joint account; each member's contribution; reached notice to both |
| Linked debts | A lends to B as a linked debt; B accepts; B repays, A confirms or rejects; adjustment accepted by both |
| Shared fixed expenses | Fixed expense on the joint account split between A and B; each pays their share by transfer; the first payment closes the reminder for both |
| Streaks | A opens the app on consecutive days (only real openings count); B sees A's current and best in A's profile |

## Offline and sync

- [ ] Airplane mode: record transactions in order, then reconnect; they upload in order, balances match the server.
- [ ] A change refused by the server stops the queue and notifies; retry and discard.
- [ ] Chat message written offline goes once on reconnection; editing offline is refused.
- [ ] Shared lists, joint accounts and social actions are refused offline at once, nothing queued.
- [ ] A change made on A's other device (or on the server) arrives through a change notice without opening anything.

## Jobs

- [ ] Hourly: a planned payment reminder and the usage reminder arrive at the chosen hour.
- [ ] Daily (12:15 Bogotá): rates stored; occurrences up to 12 months; deleted chat texts older than 30 days erased.

## Deletion

- [ ] Delete all data (signing in again within 5 minutes): finances gone, account, friends and chats kept; shared things handed over.
- [ ] Delete the profile: B sees A's messages as "Deleted user"; A cannot sign in; A's devices get no more pushes.
- [ ] Sign out on the phone and sign in as B there: nothing of A remains (lists, notifications, lock, filters).

## Release build

- [ ] `connectedMinifiedAndroidTest` with the smoke account: start, sign in, sync, one write.
- [ ] A crash in the release build appears in Crashlytics without names, emails, amounts or messages.
