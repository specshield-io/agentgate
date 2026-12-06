#!/usr/bin/env bash
# AG-N01 load test: k6 as an MCP client at 50 tools/call requests/s against the docker compose stack. Start the stack
# with the perf override first (it lifts the MCP rate limits, which would otherwise answer rate_limited):
#   COMPOSE_FILE=docker-compose.yml:docker-compose.perf.yml docker compose up --build --wait
#   perf/run.sh                  (RATE, RAMP, HOLD override 50/s, 15 s ramp, 2 min hold)
# Writes perf/results/summary.json; exits non-zero if a threshold fails. The numbers describe the machine it ran on.
set -euo pipefail
cd "$(dirname "$0")/.."
IMAGE="grafana/k6:2.3.0@sha256:2dd4756ec6e14e62778916e1eb850108e4b499304c02df56760fa0bdb0fba0b8"
mkdir -p perf/results
chmod 0777 perf/results   # the k6 image runs as a non-root user
network="${COMPOSE_PROJECT_NAME:-agentgate}_default"
docker run --rm --network "$network" -v "$PWD/perf:/perf" -e RATE -e RAMP -e HOLD \
  "$IMAGE" run --quiet /perf/mcp-tools-call.js
