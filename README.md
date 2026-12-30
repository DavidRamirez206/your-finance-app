# YourFinanceApp — backend repository

Personal finance app for Android. This repository holds the shared business rules, the backend service,
the database script and the project documentation. The Android app lives in its own repository,
`your-finance-app-android`, and builds the `rules` module from here (ADR-0016).

## Layout

```
your-finance-app/
├── docs/                 requirements, specification and technical documentation
├── src/
│   ├── rules/            Gradle project :rules (shared library)
│   └── backend/          Gradle project :backend (Spring Boot service)
│       └── src/main/resources/db/data.sql   the database script
├── gradle/, gradlew, build.gradle.kts, settings.gradle.kts
├── .env.example          configuration names; the real .env is never committed
└── README.md
```

| Folder | Contents |
|---|---|
| [`src/rules/`](src/rules/README.md) | Business rules shared by the backend and the app: pure Kotlin, tests named after acceptance criteria (ADR-0007) |
| [`src/backend/`](src/backend/README.md) | Spring Boot service: commands, change feed, scheduled jobs, rates and push notifications |
| [`src/backend/src/main/resources/db/data.sql`](src/backend/src/main/resources/db/data.sql) | The only schema script: idempotent, applied to Supabase by the CI before each deployment (ADR-0022, ADR-0042); how: [`docs/03-technical/database.md`](docs/03-technical/database.md) |
| [`docs/01-elicitation/`](docs/01-elicitation/README.md) | Requirements catalog by domain, decisions, glossary, open questions, screen notes |
| [`docs/02-specification/`](docs/02-specification/README.md) | Specification by domain with acceptance criteria |
| [`docs/03-technical/`](docs/03-technical/README.md) | Architecture, data model, non-functional requirements, decision records (ADR) |

## Build and test

Java 21 and Docker (for the PostgreSQL container of the integration tests) are needed.

```bash
./gradlew :rules:test        # business rules
./gradlew :backend:test      # backend, against PostgreSQL 16 with data.sql applied twice
./gradlew :backend:bootRun --args='--spring.profiles.active=local'
```

Configuration and secrets are described in `.env.example`; `.env` and the Firebase service-account file
stay out of the repository (see [`src/backend/README.md`](src/backend/README.md)).

## Working conventions

- One branch per stage of work, `feature/<name>`, with Conventional Commits (`feat(cur): …`, `fix(sync): …`).
- Money is integer minor units; never binary floating point (ADR-0003).
- Every requirement, rule and test carries its id (`FR-…`, `BR-…`, `AC-…`), so coverage can be traced
  from the specification to the tests.
- Code coverage (ADR-0031): `./gradlew coverage` runs the tests of `rules` and `backend` (Docker needed)
  and writes `build/reports/jacoco/index.html`.

## Everything on this computer

`scripts/local-server.sh` runs the whole backend without Supabase and without the deployed service: PostgreSQL 16
in the container `yfa-local-db` with `data.sql` applied, the service on `http://localhost:8080` and the profile
photos in a folder. It listens on this computer only and never takes the database or the storage from `.env`.

```bash
scripts/local-server.sh start           # for the app: people sign in with the Firebase project of .env
scripts/local-server.sh start --fake    # without Firebase: the header X-Test-Firebase-Uid names the caller
scripts/local-server.sh usb             # after connecting a phone: its localhost:8080 is this computer
scripts/local-server.sh data            # apply data.sql again after a change
scripts/local-server.sh status          # also: logs, psql, stop
scripts/local-server.sh reset --yes     # delete the local database and photos
```

With `start`, Firebase still signs people in and carries the notifications; everything else stays here. The app
is a debug build with `YFA_LOCAL_API_URL=http://localhost:8080` (its README, "Running against a local backend").
The database starts empty, so a phone that used another server must clear the app's data first.

## Local test server

To try the app on a phone for a few days before the cloud deployment, the backend runs on a developer
computer and an [ngrok](https://ngrok.com) tunnel publishes it over HTTPS on the free development domain
of the ngrok account (`https://<your-domain>.ngrok-free.dev`). The database stays in Supabase, so while a
test runs every change to `data.sql` is additive only: new tables, new columns with a default and new
functions, never a dropped or renamed column.

### 1. ngrok, once

```bash
sudo snap install ngrok                         # or the .deb/.tgz from https://ngrok.com/download
ngrok config add-authtoken <token>              # the token is in the ngrok dashboard; stored in ~/.config/ngrok
mkdir -p ~/.config/yfa
echo 'NGROK_URL=https://<your-domain>.ngrok-free.dev' > ~/.config/yfa/test-server.conf
```

The tunnel forwards HTTPS to `localhost:8080`, WebSocket upgrades included, so the live socket of ADR-0039
works through it. Debug builds of the app send `ngrok-skip-browser-warning` to ngrok
domains, so the tunnel never answers the app with its browser warning page. `http://127.0.0.1:4040` shows
every request that went through it.

### 2. Server and tunnel, from their own worktree

`scripts/test-server.sh` runs the backend from a separate git worktree (`../yfa-test-server` by default)
checked out at a commit you choose, so later work in this repository does not change what is being
tested, and starts the ngrok tunnel to the address of `~/.config/yfa/test-server.conf` (another file
with `YFA_TEST_CONF`; only its `NGROK_URL` line is read). It uses the repository's `.env` through a link
(never a copy) and keeps the computer from suspending while it runs (`systemd-inhibit`).

```bash
scripts/test-server.sh start <commit>     # server and tunnel
scripts/test-server.sh status             # commit, server, port 8080, tunnel and its public address
scripts/test-server.sh logs               # follow both logs (~/.local/state/yfa-test-server/)
scripts/test-server.sh update <commit>    # stop, move to another commit, start again
scripts/test-server.sh stop               # stop both and let the computer suspend again
```

Run `data.sql` in Supabase from the commit being tested before starting it. The worktree is removed with
`git worktree remove ../yfa-test-server` once the test is over. The app's README explains how to build
the matching app commit from its own worktree.

### 3. Scheduled jobs on this computer

`scripts/local-jobs.sh hourly|daily` calls `/internal/jobs/hourly` and `/internal/jobs/daily` with the
header `X-Jobs-Token` (ADR-0023). The token is read from `~/.config/yfa/jobs-token` (another file with
`YFA_JOBS_TOKEN_FILE`), which must have mode 600; it is never written in the script or in crontab, and it
is sent on standard input so it does not show in the process list. The same value goes in
`YFA_JOBS_TOKEN` of `.env`.

```bash
mkdir -p ~/.config/yfa && (umask 077 && openssl rand -hex 32 > ~/.config/yfa/jobs-token)
chmod 600 ~/.config/yfa/jobs-token
crontab -e
```

```
0 * * * * /path/to/your-finance-app/scripts/local-jobs.sh hourly
15 12 * * * /path/to/your-finance-app/scripts/local-jobs.sh daily
```

Cron uses the computer's time zone. The daily job runs at 12:15 in Bogotá (17:15 UTC), after the daily
publication of the exchange rates it stores (ADR-0023). Each call adds one line
to `~/.local/state/yfa-test-server/jobs.log` with the answer and its HTTP status:

```bash
tail -n 20 ~/.local/state/yfa-test-server/jobs.log
grep CRON /var/log/syslog | tail      # whether cron ran the jobs at all
```

### 4. Keeping the computer awake

`test-server.sh start` holds a `systemd-inhibit` lock against sleep and idle suspension until `stop`.
On GNOME also check *Settings → Power → Automatic Suspend* (off while plugged in), and closing the lid
still suspends unless `HandleLidSwitch=ignore` is set in `/etc/systemd/logind.conf`
(`sudo systemctl restart systemd-logind` afterwards). `systemd-inhibit --list` shows the lock.

## Resetting data

`scripts/reset-data.sql` deletes every user's data in one transaction and keeps the structure and the
catalogs (currencies, exchange rates, account and transaction types, payment methods, notification types,
card kinds, icons, default categories). It is meant for starting the published app with a clean database.
Nothing runs it automatically, and it refuses to run unless the confirmation is set in the same session.

1. **Database.** In the Supabase SQL editor (one run, both statements together), or with `psql`:

   ```sql
   set yfa.confirm_reset = 'delete every user';
   \i scripts/reset-data.sql          -- in the SQL editor, paste the file's content instead of this line
   ```

   Without the first line it stops with `reset refused` and deletes nothing. Running it again is harmless.
   `ResetDataIT` runs it on a database with data and checks that only the catalogs keep rows.

2. **Profile photos.** Supabase Storage keeps them outside the tables: Supabase dashboard → Storage →
   `profile-photos` → select every folder → Delete. Keep the bucket itself (private, ADR-0020).

3. **Firebase Authentication accounts.** Firebase console → Authentication → Users lists them; for a few,
   delete them there one by one. For many, with the Firebase CLI signed in to the project:

   ```bash
   npx firebase-tools auth:export users.json --format=json --project <project-id>
   ```

   and delete the exported ids with the Admin SDK's `deleteUsers` (up to 1,000 per call) from a short script
   run on your machine with a service account; then delete `users.json`, which holds every email.
   Devices registered for pushes are already gone with the tables.

4. Run `src/backend/src/main/resources/db/data.sql` again only if the structure changed meanwhile; the
   reset never removes it.

## License

YourFinanceApp is free and its code is public. It is developed by Ismael Barrionuevo (2026) and published
under the [PolyForm Noncommercial License 1.0.0](LICENSE.md): anyone can use, study, change and share it
free of charge for noncommercial purposes. Selling it or using it for commercial purposes is not allowed.
Third-party libraries, icons, sounds and fonts keep their own licenses (see `app/src/main/assets/credits.md`
and `app/src/main/assets/licenses/` in the Android repository).

- Android app: https://github.com/DavidRamirez206/your-finance-app-android
- Server, shared rules and docs: https://github.com/DavidRamirez206/your-finance-app
