#!/usr/bin/env bash
# AG-N04: the README quick start works on a clean machine. Starts the stack exactly as the README says, waits until the app and
# the authorization server are healthy within a time budget, then checks the security boundary end to end with curl:
# /mcp without a token is 401 and points to the Protected Resource Metadata, which names the authorization server; a
# client-credentials token for the MCP resource (RFC 8707) is accepted and an MCP initialize request succeeds; a token
# request without a resource is refused. Tears everything down afterwards.
#
#   scripts/fresh-clone-check.sh                     # budget 240 s, ports 8080 / 9000
#   AGENTGATE_HTTP_PORT=18080 AGENTGATE_AUTH_HTTP_PORT=19000 AGENTGATE_DB_PORT=15432 scripts/fresh-clone-check.sh
#
# The CI job (ci.yml, fresh-clone) runs it on a new GitHub-hosted runner, so the clock includes building both images
# with empty Maven and Docker caches. Needs docker (with compose), curl and jq. Synthetic data only.
set -euo pipefail

budget=${HEALTH_BUDGET_SECONDS:-240}
port=${AGENTGATE_HTTP_PORT:-8080}
auth_port=${AGENTGATE_AUTH_HTTP_PORT:-9000}
# 127.0.0.1, not localhost: compose publishes on IPv4 loopback, and "localhost" may resolve to ::1 first.
app="http://127.0.0.1:${port}"
auth="http://127.0.0.1:${auth_port}"
project=${COMPOSE_PROJECT_NAME:-agentgate-fresh-clone}
export COMPOSE_PROJECT_NAME=$project

cd "$(dirname "$0")/.."

teardown() {
  status=$?
  if [ "$status" -ne 0 ]; then
    echo "--- app and auth-server logs (last 100 lines each) ---"
    docker compose logs app --tail 100 || true
    docker compose logs auth-server --tail 100 || true
  fi
  docker compose down -v --remove-orphans >/dev/null 2>&1 || true
  exit "$status"
}
trap teardown EXIT

start=$(date +%s)
echo "docker compose up -d (budget ${budget} s to healthy, project ${project})"
docker compose up -d --build

for url in "${auth}/actuator/health" "${app}/actuator/health"; do
  until curl -fsS "$url" 2>/dev/null | grep -q '"status":"UP"'; do
    elapsed=$(($(date +%s) - start))
    if [ "$elapsed" -ge "$budget" ]; then
      echo "::error::FAILED: ${url} not healthy within ${budget} s"
      exit 1
    fi
    sleep 2
  done
done
healthy=$(($(date +%s) - start))
echo "Healthy after ${healthy} s (budget ${budget} s)"

name=$(curl -fsS "${app}/api/v1/meta" | jq -r .name)
[ "$name" = "agentgate" ] || { echo "::error::GET /api/v1/meta returned name=${name}"; exit 1; }

portal=$(curl -fsS -D - "${app}/board")
grep -q '<div id="root">' <<<"$portal" || { echo "::error::GET /board did not serve the portal"; exit 1; }
grep -qiE "^content-security-policy:.*connect-src 'self' http://[a-z0-9.]+:${auth_port}[ ;]" <<<"$portal" \
  || { echo "::error::the portal's CSP does not allow the authorization server ${auth}"; exit 1; }

challenge=$(curl -s -o /dev/null -w '%{http_code} %header{www-authenticate}' -X POST "${app}/mcp" \
  -H 'Content-Type: application/json' -d '{}')
case "$challenge" in
  "401 Bearer resource_metadata=\"${app}/.well-known/oauth-protected-resource\""*) ;;
  *) echo "::error::POST /mcp without a token returned '${challenge}', expected 401 with resource_metadata"; exit 1 ;;
esac

resource=$(curl -fsS "${app}/.well-known/oauth-protected-resource" | jq -r .resource)
[ "$resource" = "${app}/mcp" ] || { echo "::error::Protected Resource Metadata names resource ${resource}"; exit 1; }

# The local-only client from auth-server/src/main/resources/application.yml (synthetic, not a secret).
no_resource=$(curl -s -o /dev/null -w '%{http_code}' -u agentgate-playground:local-only-playground-secret-0001 \
  -d grant_type=client_credentials -d scope=tickets:read "${auth}/oauth2/token")
[ "$no_resource" = "400" ] || { echo "::error::token request without resource returned ${no_resource}, expected 400"; exit 1; }
token=$(curl -fsS -u agentgate-playground:local-only-playground-secret-0001 \
  -d grant_type=client_credentials -d scope=tickets:read --data-urlencode "resource=${resource}" \
  "${auth}/oauth2/token" | jq -r .access_token)

initialize='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"fresh-clone-check","version":"0"}}}'
server=$(curl -fsS -X POST "${app}/mcp" -H "Authorization: Bearer ${token}" -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' -d "$initialize" | jq -r .result.serverInfo.name)
[ "$server" = "agentgate" ] || { echo "::error::MCP initialize returned server=${server}, expected agentgate"; exit 1; }
tools_list='{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'
tools=$(curl -fsS -X POST "${app}/mcp" -H "Authorization: Bearer ${token}" -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' -H 'MCP-Protocol-Version: 2025-11-25' -d "$tools_list" \
  | jq -r '.result.tools | length')
[ "$tools" = "6" ] || { echo "::error::MCP tools/list returned ${tools} tools, expected 6"; exit 1; }
matches=$(curl -fsS "${app}/mcp-manifest" | jq -r .matches_lock)
[ "$matches" = "true" ] || { echo "::error::/mcp-manifest matches_lock=${matches}, expected true"; exit 1; }

echo "Passed: healthy in ${healthy} s; the portal is served with its CSP; /mcp is 401 with resource_metadata; with an MCP-audience token from the auth server, MCP initialize succeeds and tools/list returns the 6 tools; /mcp-manifest matches the lock"
