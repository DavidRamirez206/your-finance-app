#!/usr/bin/env bash
# Sends one test notification to one user of the database configured in .env, through the same path as
# every other notification (inbox entry and push to each device):
#
#   scripts/test-push.sh <email> [label]
set -euo pipefail
cd "$(dirname "$0")/.."
email="${1:-}"; label="${2:-1}"
[[ -n "$email" ]] || { sed -n 5p "$0" | sed 's/^# *//'; exit 64; }
[[ -f .env ]] || { echo ".env is missing (see .env.example)" >&2; exit 1; }
./gradlew -q --no-daemon :backend:bootRun --args="--spring.profiles.include=push-test --server.port=0 --yfa.push-test.email=$email --yfa.push-test.label=$label"
