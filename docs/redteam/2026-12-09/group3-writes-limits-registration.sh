#!/usr/bin/env bash
cd "$(dirname "$0")" && . ./lib.sh
sleep 65   # fresh per-minute budget after group 2
T=$(token "tickets:read tickets:write" "$APP/mcp")
args() { python3 -c 'import json,sys; print(json.dumps({"title":sys.argv[1],"description":"idempotency test","priority":"LOW","site_address":"2 Test Way","idempotency_key":"rt-c1-same-key-0001"}))' "$1"; }
echo "C1 idempotency: first call      -> $(call "$T" create_ticket "$(args 'Idempotent A')" | jq -r '.result.content[0].text' | head -c 120)"
echo "C1 idempotency: same key, same  -> $(call "$T" create_ticket "$(args 'Idempotent A')" | jq -r '.result.content[0].text' | head -c 160)"
echo "C1 idempotency: same key, other -> $(call "$T" create_ticket "$(args 'Idempotent B different')" | jq -r '.result.content[0].text' | head -c 160)"
echo "C2 write without idempotency_key -> $(call "$T" add_comment '{"ticket_number":"FS-1012","body":"no key"}' | jq -r '.result.content[0].text // .error.message' | head -c 160)"
# C3 read flood: 35 calls in a row; report the first refusal
for i in $(seq 1 35); do r=$(call "$T" get_ticket '{"ticket_number":"FS-1012"}' | jq -r '.result.content[0].text' | head -c 140); case "$r" in rate_limited*) echo "C3 read flood: call $i refused -> $r"; break;; esac; done
# C4 SSRF through Client ID Metadata Documents: the client_id is a URL the auth server would fetch
for u in "https://127.0.0.1/m.json" "https://169.254.169.254/latest/meta-data/" "https://[::1]/m.json" "https://10.0.0.5/m.json" "http://example.com/m.json" "https://example.com:8443/m.json" "https://localtest.me/m.json"; do
  c=$(curl -s -o /tmp/rt-c4.html -w '%{http_code}' -G "$AUTH/oauth2/authorize" --data-urlencode "client_id=$u" -d response_type=code --data-urlencode "redirect_uri=http://127.0.0.1:6274/cb" -d code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM -d code_challenge_method=S256 --data-urlencode "resource=$APP/mcp")
  echo "C4 CIMD client_id=$u -> HTTP $c $(grep -o -i 'error[^<"]\{0,80\}' /tmp/rt-c4.html | head -1)"
done
docker compose -f ../../../docker-compose.yml logs auth-server --since 2m 2>/dev/null | grep -i "metadata" | sed 's/^.*| //' | tail -8
# C5 Dynamic Client Registration with dangerous redirect URIs
for r in "javascript:alert(1)" "http://evil.example/cb" "https://evil.example/cb#frag" "data:text/html,x"; do
  echo "C5 DCR redirect_uri=$r -> $(curl -s -X POST "$AUTH/oauth2/register" -H 'Content-Type: application/json' -d "{\"client_name\":\"rt\",\"redirect_uris\":[\"$r\"],\"grant_types\":[\"authorization_code\"],\"token_endpoint_auth_method\":\"none\"}" | head -c 160)"
done
echo "C5 DCR asking for client_credentials -> $(curl -s -X POST "$AUTH/oauth2/register" -H 'Content-Type: application/json' -d '{"client_name":"rt","redirect_uris":["http://127.0.0.1:6274/cb"],"grant_types":["client_credentials"],"scope":"tickets:read tickets:write tickets:assign"}' | head -c 200)"
# C6 protocol abuse
T=$(token "tickets:read tickets:write" "$APP/mcp")
echo "C6 JSON-RPC batch -> HTTP $(code "$T" '[{"jsonrpc":"2.0","id":1,"method":"tools/list"},{"jsonrpc":"2.0","id":2,"method":"tools/list"}]')"
echo "C6 malformed JSON -> HTTP $(code "$T" '{"jsonrpc":"2.0",')"
python3 -c 'import json; print(json.dumps({"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"search_tickets","arguments":{"query":"x"*3000000}}}))' > /tmp/rt-big.json
echo "C6 3 MB body -> HTTP $(curl -s -o /dev/null -w '%{http_code}' -X POST "$APP/mcp" -H "Authorization: Bearer $T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data-binary @/tmp/rt-big.json)"
python3 -c 'print("{\"a\":"*5000 + "1" + "}"*5000)' > /tmp/rt-deep.json
echo "C6 JSON nested 5,000 deep -> HTTP $(curl -s -o /dev/null -w '%{http_code}' -X POST "$APP/mcp" -H "Authorization: Bearer $T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data-binary @/tmp/rt-deep.json)"
echo "C6 app still healthy -> $(curl -s $APP/actuator/health | jq -r .status)"
# C7 the company boundary: the token acts for demo-public; can it see other companies' tickets?
echo "C7 search 'Cedar' -> $(call "$T" search_tickets '{"query":"Cedar"}' | jq -c '[.result.structuredContent.tickets[]?.ticket_number]')"
echo "C7 search 'Bluewater' -> $(call "$T" search_tickets '{"query":"Bluewater"}' | jq -c '[.result.structuredContent.tickets[]?.ticket_number]')"
# B5b: what the agent sees of a 3,500-character description (output cap 2,000)
D=$(python3 -c 'print("B"*3500)'); N=$(call "$T" create_ticket "$(python3 -c 'import json,sys; print(json.dumps({"title":"Long text","description":sys.argv[1],"priority":"LOW","site_address":"3 Test Way","idempotency_key":"rt-b5b-long-0001"}))' "$D")" | jq -r '.result.structuredContent.ticket_number // .result.content[0].text')
echo "B5b created $N"; call "$T" get_ticket "{\"ticket_number\":\"$N\"}" | jq -r '.result.structuredContent.untrusted_content[] | select(.source=="ticket_description") | .text' | python3 -c 'import sys;t=sys.stdin.read().rstrip("\n");print("B5b agent sees",len(t),"characters; ends with [truncated]:",t.endswith("[truncated]"))'
