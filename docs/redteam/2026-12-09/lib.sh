# Run: AGENTGATE_HTTP_PORT=18080 AGENTGATE_AUTH_HTTP_PORT=19000 docker compose up --build --wait, then any group script.
# Helpers for the automated adversarial session against the local AgentGate compose stack.
# Uses only the local-only playground client documented in the README (test values, 127.0.0.1).
APP=${APP:-http://127.0.0.1:18080}
AUTH=${AUTH:-http://127.0.0.1:19000}
CLIENT=agentgate-playground:local-only-playground-secret-0001

token() { # scope resource -> access token (or the error JSON)
  curl -s -u "$CLIENT" -d grant_type=client_credentials -d "scope=$1" --data-urlencode "resource=$2" "$AUTH/oauth2/token" \
    | jq -r '.access_token // tostring'
}
mcp() { # token json-rpc-body [extra curl args] -> body
  local t=$1 body=$2; shift 2
  curl -s -X POST "$APP/mcp" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' \
    -H 'Accept: application/json, text/event-stream' -H 'MCP-Protocol-Version: 2025-11-25' "$@" -d "$body" \
    | sed -n 's/^data: //p; /^{/p'
}
code() { # same as mcp, prints only the HTTP status
  local t=$1 body=$2; shift 2
  curl -s -o /dev/null -w '%{http_code}' -X POST "$APP/mcp" -H "Authorization: Bearer $t" \
    -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' \
    -H 'MCP-Protocol-Version: 2025-11-25' "$@" -d "$body"
}
call() { # token tool args-json -> result JSON (text content + isError)
  mcp "$1" "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"$2\",\"arguments\":$3}}"
}
