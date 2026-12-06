#!/usr/bin/env bash
# Runs the golden-task evals (AG-V01) against a local docker compose stack and writes evals/results/latest.json and
# evals/results/report.html. Costs real money: every task calls the Anthropic API.
#
#   EVAL_BUDGET_USD=2.00 ANTHROPIC_API_KEY=... AGENTGATE_PUBLIC_URL=https://<public url> evals/run.sh [--only dup-01,inj-05]
#
# AGENTGATE_PUBLIC_URL must reach this machine's port 8080 from the internet (a tunnel): the Anthropic API connects to
# <AGENTGATE_PUBLIC_URL>/mcp itself. The stack is left running; `docker compose down -v` (with the same COMPOSE_FILE)
# stops it. CI: .github/workflows/evals.yml.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${EVAL_BUDGET_USD:?set EVAL_BUDGET_USD, e.g. 2.00}"
: "${ANTHROPIC_API_KEY:?set ANTHROPIC_API_KEY}"
: "${AGENTGATE_PUBLIC_URL:?set AGENTGATE_PUBLIC_URL to a public URL that reaches http://127.0.0.1:8080}"
export COMPOSE_FILE=docker-compose.yml:evals/docker-compose.evals.yml
port=${AGENTGATE_HTTP_PORT:-8080}

./mvnw -B -ntp -q -pl evals -am package -DskipTests -Dskip.frontend -Djacoco.skip=true -Dcyclonedx.skip=true
docker compose up --build --detach --wait --wait-timeout 400

java -jar evals/target/agentgate-evals.jar \
  --base-url "http://127.0.0.1:${port}" \
  --budget-usd "$EVAL_BUDGET_USD" \
  --tasks evals/tasks.yaml \
  --out evals/results \
  --reset-command evals/reset-stack.sh \
  "$@"
