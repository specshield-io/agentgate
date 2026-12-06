#!/usr/bin/env bash
# Puts the eval stack back to the demo seed before each golden task: empties every demo table (the database function
# agentgate_wipe_demo_data(), ADR 0008; the playground's spend ledger stays), then restarts the app, which seeds an
# empty database at start-up. Run by the eval runner (--reset-command); expects COMPOSE_FILE as evals/run.sh sets it.
set -euo pipefail
port=${AGENTGATE_HTTP_PORT:-8080}
docker compose exec -T postgres psql -q -U agentgate -d agentgate -v ON_ERROR_STOP=1 \
  -c "SELECT agentgate_wipe_demo_data()" >/dev/null
docker compose restart app >/dev/null 2>&1
for _ in $(seq 1 90); do
  if curl -fsS "http://127.0.0.1:${port}/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
    exit 0
  fi
  sleep 2
done
echo "reset-stack: the app did not become healthy within 180 s" >&2
exit 1
