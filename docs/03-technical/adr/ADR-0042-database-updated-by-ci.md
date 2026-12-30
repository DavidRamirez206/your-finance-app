# ADR-0042 — The CI updates the database before each deployment

- **Status:** accepted
- **Date:** 2026-12-29
- **Deciders:** product owner

## Context

`data.sql` was run by hand in the SQL editor of Supabase before each deployment. Nothing prevented Render
from deploying a server that needs what the database does not have yet.

## Decision drivers

- The database first and then the server, always in that order.
- The running server does not get the password of the owner of the database: its two roles are limited on
  purpose (ADR-0022).
- Zero cost during the beta, and one setup.

## Options considered

### Option 1 — A step of the CI, after the tests

- Render already waits for the CI (ADR-0018). The step belongs to the same check as the tests, so Render
  never sees it pass before the database is updated.
- The password is a secret of the repository, and only this step receives it. GitHub does not give secrets
  to pull requests from forks.
- When Supabase changes that password, the secret changes too.

### Option 2 — The pre-deploy command of Render

- Made for this, but only for paid services, and its variables are those of the running server.

### Option 3 — The server runs it when it starts

- Nothing to set up in GitHub.
- The running server would hold the password of the owner, and would run the script on every restart.

### Option 4 — By hand, as until now

- Every deployment waits for a person.

## Decision outcome

Chosen: option 1. On `master`, after the tests, `scripts/update-database.sh` runs `data.sql` with the
connection of the session pooler, because the runners of GitHub have no IPv6.

## Consequences

- `data.sql` runs on every push to `master`, also when it did not change: it is idempotent.
- It is one transaction. When it fails nothing changes, the check fails and the previous server goes on.
- The previous server works with the updated database until the new one is ready, so changes only add.
- The log of the CI is public: it shows the code and the line of an error, never its text, which can hold
  the value of a row.
- What someone saves at that moment waits for the script. The script gives up its turn after 10 seconds
  of waiting for others, and tries three times.
- The first time, two secrets are added (`database.md`). Without them the check fails and nothing is deployed.
