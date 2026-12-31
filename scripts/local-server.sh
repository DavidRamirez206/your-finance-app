#!/usr/bin/env bash
# Runs the whole backend on this computer: PostgreSQL in a container, the service and the profile photos in a
# folder. Nothing is read from or written to Supabase or the deployed service.
#
#   ./local-server.sh start          server for the app: sign-in with the Firebase project of .env
#   ./local-server.sh start --fake   server without Firebase nor scheduled jobs: the caller is named by a header (tests)
#   ./local-server.sh data           apply db/data.sql again (the server can stay on)
#   ./local-server.sh status | logs | usb
#   ./local-server.sh psql           open the local database
#   ./local-server.sh stop           stop the server and the database; the data stays
#   ./local-server.sh reset --yes    stop and delete the local database and photos
#
# From .env it takes only the two Firebase settings (GOOGLE_APPLICATION_CREDENTIALS and FIREBASE_WEB_API_KEY),
# never the database or the storage. Everything listens on 127.0.0.1 only: a phone reaches it over USB with
# "adb reverse", at http://localhost:<port>, which only debug builds of the app may call.
set -euo pipefail

repo="$(cd "$(dirname "$0")/.." && pwd)"
state="${YFA_LOCAL_STATE:-$HOME/.local/state/yfa-local}"
port="${PORT:-8080}"
db_port="${YFA_LOCAL_DB_PORT:-55432}"
container="yfa-local-db"
volume="yfa-local-db"
pid_file="$state/server.pid"
log="$state/server.log"
# Only for this container, which listens on this computer alone.
db_password="local-only"
umask 077
mkdir -p "$state"

alive() { [[ -f "$pid_file" ]] && kill -0 "$(cat "$pid_file")" 2>/dev/null; }

sql() { docker exec -i "$container" psql -U postgres -d yfa -v ON_ERROR_STOP=1 -q "$@"; }

database() {
  if ! docker inspect "$container" >/dev/null 2>&1; then
    docker run -d --name "$container" -e POSTGRES_PASSWORD="$db_password" -e POSTGRES_DB=yfa \
      -v "$volume:/var/lib/postgresql/data" -p "127.0.0.1:$db_port:5432" postgres:16-alpine >/dev/null
  else
    docker start "$container" >/dev/null
  fi
  # Over TCP: while the image prepares a new database it answers only on its own socket.
  for _ in $(seq 1 60); do docker exec "$container" pg_isready -q -h 127.0.0.1 -U postgres -d yfa && return 0; sleep 1; done
  echo "the database does not answer; see: docker logs $container" >&2; exit 1
}

data() {
  # data.sql takes back the grants of the roles every Supabase project has, so they must exist here too.
  sql <<'SQL'
do $$ declare r text; begin
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if not exists (select 1 from pg_roles where rolname = r) then execute format('create role %I nologin', r); end if;
  end loop;
end $$;
SQL
  sql -f - < "$repo/src/backend/src/main/resources/db/data.sql" >/dev/null
  sql -c "alter role yfa_backend with login password '$db_password'" -c "alter role yfa_system with login password '$db_password'"
  echo "data.sql applied to the local database"
}

# One setting of .env by name; the rest of the file is not used.
from_env() { [[ -f "$repo/.env" ]] && sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*//p" "$repo/.env" | tail -n 1 | tr -d '"'"'" || true; }

start() {
  if alive; then echo "already running; use stop first" >&2; exit 1; fi
  if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$port/"; then echo "port $port is taken by another program; choose one with PORT=" >&2; exit 1; fi
  local settings=()
  if [[ "${1:-}" == "--fake" ]]; then
    # The tests of the app live on past days: jobs that go by today's date would add to what they compare.
    settings+=(YFA_AUTH_MODE=fake YFA_JOBS_SCHEDULE_ENABLED=false)
  else
    local credentials; credentials="$(from_env GOOGLE_APPLICATION_CREDENTIALS)"
    [[ -n "$credentials" ]] || { echo "GOOGLE_APPLICATION_CREDENTIALS is missing in .env; without Firebase use: $0 start --fake" >&2; exit 1; }
    settings+=(YFA_AUTH_MODE=firebase "GOOGLE_APPLICATION_CREDENTIALS=$credentials" "FIREBASE_WEB_API_KEY=$(from_env FIREBASE_WEB_API_KEY)")
  fi
  database
  data
  (cd "$repo" && ./gradlew --no-daemon --console=plain -q :backend:bootJar)
  local jar; jar="$(ls -t "$repo"/src/backend/build/libs/*.jar | grep -v plain | head -n 1)"
  # The process is the server itself (exec), so stop ends it.
  # An empty environment: no setting of the shell can point the server to another database.
  (cd "$state" && exec setsid nohup env -i "PATH=$PATH" "HOME=$HOME" "LANG=${LANG:-C.UTF-8}" "PORT=$port" \
    SPRING_PROFILES_ACTIVE=local SERVER_ADDRESS=127.0.0.1 \
    "YFA_DB_URL=jdbc:postgresql://127.0.0.1:$db_port/yfa" YFA_DB_USER=yfa_backend "YFA_DB_PASSWORD=$db_password" \
    YFA_SYSTEM_DB_USER=yfa_system "YFA_SYSTEM_DB_PASSWORD=$db_password" \
    YFA_PHOTOS_MODE=local "YFA_PHOTOS_FOLDER=$state/photos" "${settings[@]}" \
    java -Xmx512m -jar "$jar" >>"$log" 2>&1 </dev/null) &
  echo $! >"$pid_file"
  for _ in $(seq 1 60); do
    alive || { echo "the server stopped; last lines of $log:" >&2; tail -n 5 "$log" >&2; exit 1; }
    if curl -fs -o /dev/null --max-time 2 "http://127.0.0.1:$port/health"; then echo "server ready at http://localhost:$port"; return 0; fi
    sleep 1
  done
  echo "the server does not answer yet; see: $0 logs" >&2; exit 1
}

stop() {
  if alive; then
    kill "$(cat "$pid_file")"
    for _ in $(seq 1 20); do alive || break; sleep 1; done
    echo "server stopped"
  else echo "server not running"; fi
  rm -f "$pid_file"
  docker stop "$container" >/dev/null 2>&1 && echo "database stopped; its data stays" || true
}

case "${1:-}" in
  start) start "${2:-}" ;;
  data) database; data ;;
  stop) stop ;;
  status)
    if alive; then echo "server:   running (pid $(cat "$pid_file")) at http://localhost:$port"; else echo "server:   not running"; fi
    echo "database: $(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || echo "not created")" ;;
  logs) touch "$log"; tail -n 50 -f "$log" ;;
  usb) for phone in $(adb devices | awk '$2 == "device" {print $1}'); do adb -s "$phone" reverse "tcp:$port" "tcp:$port" >/dev/null && echo "linked: $phone"; done ;;
  psql) docker exec -it "$container" psql -U postgres -d yfa ;;
  reset)
    [[ "${2:-}" == "--yes" ]] || { echo "this deletes the local database and photos; to do it: $0 reset --yes" >&2; exit 2; }
    stop; docker rm "$container" >/dev/null 2>&1 || true; docker volume rm "$volume" >/dev/null 2>&1 || true
    rm -rf -- "$state/photos"; echo "local data deleted" ;;
  *) echo "usage: $0 start [--fake] | data | status | logs | usb | psql | stop | reset --yes" >&2; exit 2 ;;
esac
