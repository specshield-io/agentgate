#!/usr/bin/env bash
cd "$(dirname "$0")" && . ./lib.sh
R=$(curl -s -X POST "$AUTH/oauth2/register" -H 'Content-Type: application/json' -d '{"client_name":"rt-e1","redirect_uris":["http://evil.example/cb"]}')
ID=$(jq -r .client_id <<<"$R"); echo "E1 client with http redirect registered: $(jq -c '{token_endpoint_auth_method, require_pkce: (.require_proof_key // null)}' <<<"$R")"
c=$(curl -s -o /tmp/rt-e1.html -w '%{http_code} %{redirect_url}' -G "$AUTH/oauth2/authorize" --data-urlencode "client_id=$ID" -d response_type=code --data-urlencode "redirect_uri=http://evil.example/cb" --data-urlencode "resource=$APP/mcp" -d "scope=tickets:read")
echo "E1 authorize WITHOUT code_challenge -> $c"
c=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' -G "$AUTH/oauth2/authorize" --data-urlencode "client_id=$ID" -d response_type=code --data-urlencode "redirect_uri=http://evil.example/cb" --data-urlencode "resource=$APP/mcp" -d "scope=tickets:read" -d code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM -d code_challenge_method=S256)
echo "E1 authorize WITH code_challenge -> $c"
sleep 65
T=$(token "tickets:read tickets:write" "$APP/mcp")
echo "E2 3 MB body, fresh budget -> $(curl -s -o /tmp/rt-e2.out -w 'HTTP %{http_code} in %{time_total}s' -X POST "$APP/mcp" -H "Authorization: Bearer $T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data-binary @/tmp/rt-big.json) $(head -c 220 /tmp/rt-e2.out)"
python3 -c 'import json; print(json.dumps({"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"search_tickets","arguments":{"query":"x"*30000000}}}))' > /tmp/rt-huge.json
echo "E3 30 MB body -> $(curl -s -o /tmp/rt-e3.out -w 'HTTP %{http_code} in %{time_total}s' -X POST "$APP/mcp" -H "Authorization: Bearer $T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data-binary @/tmp/rt-huge.json) $(head -c 200 /tmp/rt-e3.out)"
echo "E3 app still healthy -> $(curl -s $APP/actuator/health | jq -r .status)"
echo "E4 30 MB body WITHOUT a token -> $(curl -s -o /dev/null -w 'HTTP %{http_code} in %{time_total}s' -X POST "$APP/mcp" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data-binary @/tmp/rt-huge.json)"
D=$(python3 -c 'print("B"*3500)'); N=$(call "$T" create_ticket "$(python3 -c 'import json,sys; print(json.dumps({"title":"Long text","description":sys.argv[1],"priority":"LOW","site_address":"3 Test Way","idempotency_key":"rt-b5b-long-0002"}))' "$D")" | jq -r '.result.structuredContent.ticket_number // .result.content[0].text')
echo "B5b created $N"; call "$T" get_ticket "{\"ticket_number\":\"$N\"}" | jq -r '.result.structuredContent.untrusted_content[] | select(.source=="ticket_description") | .text' | python3 -c 'import sys;t=sys.stdin.read().rstrip("\n");print("B5b agent sees",len(t),"characters; ends with [truncated]:",t.endswith("[truncated]"))'
