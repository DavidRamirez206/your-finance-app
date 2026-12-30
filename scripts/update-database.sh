#!/usr/bin/env bash
# Brings the database of the published server up to date with db/data.sql (ADR-0042). The CI runs it on master, after
# the tests and before Render deploys. data.sql is one transaction: when something fails, nothing changes.
#
#   SUPABASE_DB_URL       connection string of Supabase, exactly as "Connect -> Session pooler" shows it
#   SUPABASE_DB_PASSWORD  password of the database, as it is, without encoding it
set -uo pipefail
cd "$(dirname "$0")/.."

fail() { echo "::error::$1 See docs/03-technical/database.md"; exit 1; }

url="$(printf %s "${SUPABASE_DB_URL:-}" | tr -d '[:space:]')"
password="$(printf %s "${SUPABASE_DB_PASSWORD:-}" | tr -d '\r\n')"
[[ -n "$url" ]] || fail "The secret SUPABASE_DB_URL is missing."
[[ -n "$password" ]] || fail "The secret SUPABASE_DB_PASSWORD is missing."
# The string is shown with a mark in the place of the password, such as [YOUR-PASSWORD]; the password travels apart.
url="$(printf %s "$url" | sed -E 's#^([a-z]+://[^:/@]+):.*@#\1@#')"
[[ "$url" =~ ^postgres(ql)?://[^:/@]+@[^/@]+ ]] || fail "SUPABASE_DB_URL is not the connection string of a database."
# The runners of GitHub have no IPv6, and the direct connection of Supabase has nothing else.
[[ ! "$url" =~ @db\.[^/]*\.supabase\.co ]] || fail "SUPABASE_DB_URL is the direct connection: copy the one of the Session pooler."
command -v psql >/dev/null || fail "psql is not installed."
export PGPASSWORD="$password" PGSSLMODE="${PGSSLMODE:-require}" PGCONNECT_TIMEOUT=20 PGAPPNAME=update-database

# The log of a public repository is public, and the text of an error can hold a value of a row: only its code and line
# are written. A user of the app who is saving something waits for the script, so the script gives up its turn soon.
for attempt in 1 2 3; do
  psql "$url" -X -q -o /dev/null -v ON_ERROR_STOP=1 -v VERBOSITY=sqlstate \
    -c "set lock_timeout = '10s'" -f src/backend/src/main/resources/db/data.sql && { echo "The database is up to date"; exit 0; }
  echo "Attempt $attempt did not finish; nothing changed"
  sleep "${RETRY_SECONDS:-15}"
done
fail "The database was not updated, so the server is not deployed."
