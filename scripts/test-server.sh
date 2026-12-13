#!/usr/bin/env bash
# Runs the backend and its ngrok tunnel for a test on a phone. The backend runs from a separate git
# worktree at a fixed commit, so later work in this repository does not change what is being tested.
#
#   ./test-server.sh start <commit>    create or move the worktree to <commit>, start the server and the tunnel
#   ./test-server.sh update <commit>   stop, move to <commit>, start again
#   ./test-server.sh stop              stop the server and the tunnel (and stop keeping the computer awake)
#   ./test-server.sh status            commit, server, port and tunnel
#   ./test-server.sh logs              follow the server and tunnel logs
#
#   ./test-server.sh usb               link the phone again after reconnecting its cable (YFA_TUNNEL=usb)
#
# The tunnel's address is read from ~/.config/yfa/test-server.conf (another file with YFA_TEST_CONF):
#   NGROK_URL=https://<your-domain>.ngrok-free.dev
# With YFA_TUNNEL=usb there is no tunnel: the phone, connected with adb, reaches the server through
# "adb reverse" at http://localhost:8080, which only debug builds of the app may call over plain HTTP.
set -euo pipefail

repo="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
worktree="${YFA_TEST_WORKTREE:-$(dirname "$repo")/yfa-test-server}"
state="${YFA_TEST_STATE:-$HOME/.local/state/yfa-test-server}"
conf="${YFA_TEST_CONF:-$HOME/.config/yfa/test-server.conf}"
port="${PORT:-8080}"
mode="${YFA_TUNNEL:-ngrok}"
pid_file="$state/server.pid"
tunnel_pid_file="$state/ngrok.pid"
awake_file="$state/awake.pid"
log="$state/server.log"
tunnel_log="$state/ngrok.log"
mkdir -p "$state"

# The phone's localhost:<port> goes to this computer's port while the phone stays connected to adb.
usb_link() {
  command -v adb >/dev/null || { echo "adb is not installed" >&2; return 1; }
  if adb reverse "tcp:$port" "tcp:$port" >/dev/null 2>&1; then echo "phone linked: its localhost:$port is this computer"
  else echo "no phone answers to adb; connect it and run: $0 usb" >&2; fi
}

alive() { [[ -f "$1" ]] && kill -0 "$(cat "$1")" 2>/dev/null; }

# Only the NGROK_URL line is read; the file is never executed.
tunnel_url() {
  [[ -f "$conf" ]] || { echo "missing $conf with NGROK_URL=https://<your-domain>.ngrok-free.dev" >&2; return 1; }
  local url
  url="$(sed -n 's/^[[:space:]]*NGROK_URL[[:space:]]*=[[:space:]]*//p' "$conf" | tail -n 1 | tr -d '"'"'"'[:space:]')"
  [[ "$url" == https://* ]] || { echo "NGROK_URL in $conf must start with https://" >&2; return 1; }
  echo "$url"
}

checkout() {
  # Resolved in the repository, so HEAD or a branch name means this repository's, not the worktree's.
  local commit
  commit="$(git -C "$repo" rev-parse --verify --quiet "$1^{commit}")" || { echo "unknown commit: $1" >&2; exit 1; }
  if [[ -d "$worktree" ]]; then
    git -C "$worktree" checkout --quiet --detach "$commit"
  else
    git -C "$repo" worktree add --detach "$worktree" "$commit"
  fi
  # The configuration stays in the repository's .env, linked, never copied.
  ln -sfn "$repo/.env" "$worktree/.env"
}

start() {
  if alive "$pid_file" || alive "$tunnel_pid_file"; then echo "already running; use update or stop" >&2; exit 1; fi
  [[ -f "$repo/.env" ]] || { echo "$repo/.env is missing (see .env.example)" >&2; exit 1; }
  local url=""
  if [[ "$mode" != usb ]]; then
    command -v ngrok >/dev/null || { echo "ngrok is not installed (see the README, Local test server)" >&2; exit 1; }
    url="$(tunnel_url)"
  fi
  checkout "$1"
  echo "=== $(date '+%Y-%m-%d %H:%M:%S %z') start at $(git -C "$worktree" rev-parse --short HEAD)" >>"$log"
  # Each in its own process group, so stop ends Gradle with the Java process it starts, and ngrok.
  (cd "$worktree" && setsid nohup ./gradlew --no-daemon :backend:bootRun >>"$log" 2>&1 & echo $! >"$pid_file")
  if [[ "$mode" == usb ]]; then
    usb_link || true
  else
    echo "=== $(date '+%Y-%m-%d %H:%M:%S %z') tunnel $url -> localhost:$port" >>"$tunnel_log"
    setsid nohup ngrok http "$port" --url="$url" --log=stdout >>"$tunnel_log" 2>&1 &
    echo $! >"$tunnel_pid_file"
  fi
  # Keep the computer from suspending while the server runs.
  setsid nohup systemd-inhibit --what=sleep:idle --who=yfa-test-server --why="YourFinanceApp test server" sleep infinity >/dev/null 2>&1 &
  echo $! >"$awake_file"
  echo "started at $(git -C "$worktree" rev-parse --short HEAD); ${url:+tunnel $url}${url:-phone over adb at http://localhost:$port}"
  echo "the server takes about a minute to answer; check with: $0 status"
}

stop_one() {
  local file="$1" name="$2"
  if alive "$file"; then kill -- "-$(cat "$file")" 2>/dev/null || kill "$(cat "$file")" 2>/dev/null || true; echo "$name stopped"; else echo "$name not running"; fi
  rm -f "$file"
}

# The server's java process may outlive Gradle in a process group of its own: it is found by the worktree in
# its command line and stopped too, so the port is free for the next start.
stop_java() {
  local pids
  pids=$(pgrep -f "java.*$worktree" || true)
  if [[ -n "$pids" ]]; then kill $pids 2>/dev/null || true; fi
  for _ in $(seq 1 20); do pgrep -f "java.*$worktree" >/dev/null || return 0; sleep 1; done
}

stop() {
  stop_one "$pid_file" "server"
  stop_java
  stop_one "$tunnel_pid_file" "tunnel"
  stop_one "$awake_file" "suspend lock"
}

status() {
  if [[ -d "$worktree" ]]; then echo "commit:  $(git -C "$worktree" log -1 --format='%h %s')"; fi
  if alive "$pid_file"; then echo "server:  running (pid $(cat "$pid_file"))"; else echo "server:  not running"; fi
  if curl -s -o /dev/null --max-time 3 "http://127.0.0.1:$port/"; then echo "port:    $port answers"; else echo "port:    $port does not answer yet"; fi
  if alive "$tunnel_pid_file"; then
    local public
    public="$(curl -s --max-time 3 http://127.0.0.1:4040/api/tunnels | grep -o '"public_url":"[^"]*"' | head -n 1 | cut -d'"' -f4 || true)"
    echo "tunnel:  running (pid $(cat "$tunnel_pid_file"))${public:+, $public}"
  else
    echo "tunnel:  not running"
  fi
  if command -v adb >/dev/null && adb reverse --list 2>/dev/null | grep -q "tcp:$port"; then echo "usb:     phone linked to port $port"; fi
  if alive "$awake_file"; then echo "suspend: blocked"; else echo "suspend: allowed"; fi
}

case "${1:-}" in
  start) [[ -n "${2:-}" ]] || { echo "usage: $0 start <commit>" >&2; exit 2; }; start "$2" ;;
  update) [[ -n "${2:-}" ]] || { echo "usage: $0 update <commit>" >&2; exit 2; }; stop; start "$2" ;;
  stop) stop ;;
  status) status ;;
  usb) usb_link ;;
  logs) touch "$log" "$tunnel_log"; tail -n 50 -f "$log" "$tunnel_log" ;;
  *) echo "usage: $0 start <commit> | update <commit> | stop | status | usb | logs" >&2; exit 2 ;;
esac
