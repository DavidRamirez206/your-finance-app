#!/usr/bin/env bash
# Runs a job of the local test server without waiting for its time (ADR-0023, ADR-0043): ./local-jobs.sh hourly|daily
#
# The token is read from a file readable by its owner only (mode 600), never from this script, and is sent
# on standard input so it does not appear in the process list.
set -euo pipefail

job="${1:-}"
case "$job" in
  hourly|daily) ;;
  *) echo "usage: $0 hourly|daily" >&2; exit 2 ;;
esac

token_file="${YFA_JOBS_TOKEN_FILE:-$HOME/.config/yfa/jobs-token}"
base_url="${YFA_LOCAL_URL:-http://127.0.0.1:8080}"
log_dir="${YFA_TEST_STATE:-$HOME/.local/state/yfa-test-server}"
mkdir -p "$log_dir"
log="$log_dir/jobs.log"

stamp() { date '+%Y-%m-%d %H:%M:%S %z'; }

if [[ ! -f "$token_file" ]]; then
  echo "$(stamp) $job: token file $token_file not found" >>"$log"; exit 1
fi
if [[ "$(stat -c %a "$token_file")" != "600" ]]; then
  echo "$(stamp) $job: $token_file must have mode 600 (chmod 600 \"$token_file\")" >>"$log"; exit 1
fi

token="$(tr -d '[:space:]' <"$token_file")"
if answer="$(printf 'X-Jobs-Token: %s\n' "$token" | curl -sS --fail-with-body -X POST -H @- --max-time 300 -w ' HTTP %{http_code}' "$base_url/internal/jobs/$job" 2>&1)"; then
  echo "$(stamp) $job: $answer" >>"$log"
else
  echo "$(stamp) $job: failed: $answer" >>"$log"; exit 1
fi
