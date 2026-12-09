#!/usr/bin/env bash
# Runs the backend for a test on a phone, from a separate git worktree at a fixed commit, so later work in
# this repository does not change what is being tested.
#
#   ./test-server.sh start <commit>    create or move the worktree to <commit> and start the server
#   ./test-server.sh update <commit>   stop, move to <commit>, start again
#   ./test-server.sh stop              stop the server (and stop keeping the computer awake)
#   ./test-server.sh status            commit, process and port
#   ./test-server.sh logs              follow the server log
set -euo pipefail

repo="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
worktree="${YFA_TEST_WORKTREE:-$(dirname "$repo")/yfa-test-server}"
state="${YFA_TEST_STATE:-$HOME/.local/state/yfa-test-server}"
pid_file="$state/server.pid"
awake_file="$state/awake.pid"
log="$state/server.log"
mkdir -p "$state"

running() { [[ -f "$pid_file" ]] && kill -0 "$(cat "$pid_file")" 2>/dev/null; }

checkout() {
  local commit="$1"
  git -C "$repo" rev-parse --verify --quiet "$commit^{commit}" >/dev/null || { echo "unknown commit: $commit" >&2; exit 1; }
  if [[ -d "$worktree" ]]; then
    git -C "$worktree" checkout --quiet --detach "$commit"
  else
    git -C "$repo" worktree add --detach "$worktree" "$commit"
  fi
  # The configuration stays in the repository's .env, linked, never copied.
  ln -sfn "$repo/.env" "$worktree/.env"
}

start() {
  if running; then echo "already running (pid $(cat "$pid_file")); use update or stop" >&2; exit 1; fi
  [[ -f "$repo/.env" ]] || { echo "$repo/.env is missing (see .env.example)" >&2; exit 1; }
  checkout "$1"
  echo "=== $(date '+%Y-%m-%d %H:%M:%S %z') start at $(git -C "$worktree" rev-parse --short HEAD)" >>"$log"
  # Its own process group, so stop ends Gradle and the Java process it starts.
  (cd "$worktree" && setsid nohup ./gradlew --no-daemon :backend:bootRun >>"$log" 2>&1 & echo $! >"$pid_file")
  # Keep the computer from suspending while the server runs.
  setsid nohup systemd-inhibit --what=sleep:idle --who=yfa-test-server --why="YourFinanceApp test server" sleep infinity >/dev/null 2>&1 &
  echo $! >"$awake_file"
  echo "started at $(git -C "$worktree" rev-parse --short HEAD); log: $log"
}

stop() {
  if running; then
    kill -- "-$(cat "$pid_file")" 2>/dev/null || true
    echo "stopped"
  else
    echo "not running"
  fi
  rm -f "$pid_file"
  if [[ -f "$awake_file" ]]; then kill "$(cat "$awake_file")" 2>/dev/null || true; rm -f "$awake_file"; fi
}

case "${1:-}" in
  start) [[ -n "${2:-}" ]] || { echo "usage: $0 start <commit>" >&2; exit 2; }; start "$2" ;;
  update) [[ -n "${2:-}" ]] || { echo "usage: $0 update <commit>" >&2; exit 2; }; stop; start "$2" ;;
  stop) stop ;;
  status)
    if [[ -d "$worktree" ]]; then echo "commit: $(git -C "$worktree" log -1 --format='%h %s')"; fi
    if running; then echo "running (pid $(cat "$pid_file"))"; else echo "not running"; fi
    if curl -s -o /dev/null --max-time 3 "http://127.0.0.1:${PORT:-8080}/"; then echo "port ${PORT:-8080} answers"; fi
    ;;
  logs) tail -n 100 -f "$log" ;;
  *) echo "usage: $0 start <commit> | update <commit> | stop | status | logs" >&2; exit 2 ;;
esac
