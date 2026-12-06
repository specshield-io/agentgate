#!/usr/bin/env bash
# Runs the Playwright suite inside the pinned Playwright Linux image, so screenshots render exactly as in CI. The
# container uses the host network: the portal (127.0.0.1:8080) and the authorization server (localhost:9000, the
# issuer in every token) are reached at the same URLs as from a browser on the host. Start the stack first:
#   docker compose up --build --wait
# Usage: scripts/e2e-docker.sh [playwright test arguments], e.g. --update-snapshots
set -euo pipefail

IMAGE="mcr.microsoft.com/playwright:v1.65.0-noble@sha256:9beb546099e11f52d62e505537914870e01a67e0e6b00ae41da4775324e73dbe"
cd "$(dirname "$0")/.."

# The host's native platform: Chromium crashes under QEMU emulation. Text rendering can differ slightly between arm64
# and amd64; CI (amd64) is the reference, and its manual "update snapshots" run produces amd64 baselines. node_modules
# lives in a named volume: the image is Linux, the host may not be.
exec docker run --rm --init --ipc=host --network host \
  -e E2E_BASE_URL="${E2E_BASE_URL:-http://127.0.0.1:8080}" -e CI \
  -v "$PWD":/work -v "agentgate-e2e-node-modules-$(docker info --format "{{.Architecture}}")":/work/node_modules -w /work \
  "$IMAGE" \
  bash -c 'npm ci --no-audit --no-fund --loglevel=error && npx playwright test "$@"' bash "$@"
