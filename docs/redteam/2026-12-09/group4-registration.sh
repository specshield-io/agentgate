#!/usr/bin/env bash
# D1–D2: what a self-registered client can get. D2 found F1 (http redirect URIs on any host), fixed by AG-S09.
cd "$(dirname "$0")" && . ./lib.sh
R=$(curl -s -X POST "$AUTH/oauth2/register" -H 'Content-Type: application/json' -d '{"client_name":"rt-d1","redirect_uris":["http://127.0.0.1:6274/cb"],"grant_types":["client_credentials"],"scope":"tickets:read tickets:write tickets:assign"}')
echo "D1 registered: $(jq -c '{grant_types, scope, token_endpoint_auth_method}' <<<"$R")"
ID=$(jq -r .client_id <<<"$R"); SEC=$(jq -r .client_secret <<<"$R")
echo "D1 client_credentials with it: $(curl -s -u "$ID:$SEC" -d grant_type=client_credentials -d scope=tickets:read --data-urlencode "resource=$APP/mcp" "$AUTH/oauth2/token")"
for r in "javascript:alert(1)" "http://evil.example/cb" "data:text/html,x"; do
  echo "D2 redirect_uri $r -> $(curl -s -X POST "$AUTH/oauth2/register" -H 'Content-Type: application/json' -d "{\"client_name\":\"rt\",\"redirect_uris\":[\"$r\"]}" | jq -c '{error, client_id: (.client_id // null)}')"
done
