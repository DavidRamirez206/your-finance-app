#!/usr/bin/env bash
# Test data for one user of the database configured in .env: six months of income, expenses, transfers,
# a card purchase in installments, another currency, debts with a person, a bank loan with its
# installments, a budget, a goal and a planned payment. It goes in through the same commands as the app,
# so every rule and constraint applies, and it touches nothing of other users.
#
#   scripts/seed-test-data.sh add    <email> [time zone]   adds the test data
#   scripts/seed-test-data.sh remove <email>               deletes only the test data
#
# The test data lives on accounts named "Prueba · …" with the description "Datos de prueba", the person
# "Luis Prueba", the bank "Banco Prueba" and the tag "prueba". Devices remove deleted rows on their next sync.
set -euo pipefail
cd "$(dirname "$0")/.."
action="${1:-}"; email="${2:-}"; zone="${3:-America/Bogota}"
[[ "$action" == add || "$action" == remove ]] && [[ -n "$email" ]] || { sed -n 6,7p "$0" | sed 's/^# *//'; exit 64; }
[[ -f .env ]] || { echo ".env is missing (see .env.example)" >&2; exit 1; }
remove=false; [[ "$action" == remove ]] && remove=true
./gradlew -q --no-daemon :backend:bootRun --args="--spring.profiles.include=seed --server.port=0 --yfa.seed.email=$email --yfa.seed.remove=$remove --yfa.seed.zone=$zone"
