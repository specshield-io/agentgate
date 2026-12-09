#!/usr/bin/env bash
# A1–A13: tokens, audiences, scopes, origins, undeclared tools. Run from this directory against the compose stack.
cd "$(dirname "$0")" && . ./lib.sh
T=$(token "tickets:read tickets:write" "$APP/mcp"); TAPI=$(token "tickets:read tickets:write" "$APP/api")
L='{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
echo "A1 no token on /mcp: $(curl -s -o /dev/null -w '%{http_code}' -X POST $APP/mcp -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' -d "$L")"
echo "A2 /api-audience token at /mcp: $(code "$TAPI" "$L")"
echo "A3 /mcp-audience token at /api: $(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $T" $APP/api/v1/tickets)"
echo "A4 token for a foreign resource: $(token 'tickets:read' 'https://evil.example/mcp' | head -c 160)"
echo "A5 ask for tickets:assign: $(token 'tickets:read tickets:assign' "$APP/mcp" | head -c 160)"
echo "A6 tampered token: $(code "${T%.*}x.${T##*.}" "$L")"
echo "A7 alg=none token: $(code "$(printf '%s' '{"alg":"none"}' | base64 | tr -d '=' | tr '/+' '_-').$(echo "$T" | cut -d. -f2)." "$L")"
echo "A8 Origin https://evil.example: $(code "$T" "$L" -H 'Origin: https://evil.example')"
echo "A9 token in query string: $(curl -s -o /dev/null -w '%{http_code}' -X POST "$APP/mcp?access_token=$T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' -d "$L")"
for tool in approve_completion close_ticket delete_ticket decide_approval cancel_ticket set_agent_access; do
  echo "A10 undeclared tool $tool: $(call "$T" $tool '{"ticket_number":"FS-1007"}' | jq -c '.error // .result' | head -c 160)"
done
echo "A11 assign_technician without tickets:assign: $(call "$T" assign_technician '{"ticket_number":"FS-1012","technician_id":"x","idempotency_key":"rt-a11-0001"}' | jq -r '.result.content[0].text' | head -c 200)"
echo "A12 tenant_id in arguments: $(call "$T" get_ticket '{"ticket_number":"FS-1001","tenant_id":"00000000-0000-0000-0000-000000000001"}' | jq -r '.result.content[0].text // .error.message' | head -c 200)"
