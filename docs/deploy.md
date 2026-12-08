# Deploying AgentGate (hosted demo)

AgentGate runs on the shared SpecShield Labs AWS stack that Ledgerline's Terraform owns
([specshield-io/ledgerline](https://github.com/specshield-io/ledgerline) `infra/envs/prod`, modules `agentgate` and
`agentgate_auth`): one ECS Fargate cluster, one load balancer with the `*.labs.specshieldlab.com` certificate, and one
RDS PostgreSQL 17 instance. Synthetic data only.

| Service | URL | Image (Dockerfile target) | Task |
|---|---|---|---|
| App: portal, REST API, MCP endpoint | https://agentgate.labs.specshieldlab.com | `app` | 0.25 vCPU, 1 GB, port 8080 |
| Authorization server | https://auth.labs.specshieldlab.com | `auth-server` | 0.25 vCPU, 1 GB, port 9000, always exactly one task (state in memory) |

Database `agentgate`: owned by `agentgate_owner`, which runs Flyway. The app logs in as `agentgate_app`, a member of
`agentgate_runtime`, which gets only what `db/migration/afterMigrate.sql` grants it (ADR 0002, `TwoDatabaseRolesIT`).

The agent playground is **off** (`AGENTGATE_PLAYGROUND_ENABLED=false`): no Anthropic key is stored and nothing is
spent. Visitors connect their own MCP client.

**Cost:** about US$29 a month on top of Ledgerline (two always-on Fargate tasks and their public IPv4 addresses; the
load balancer and database are shared). The account's AWS Budget alerts apply.

## First deployment (once)

Needs: AWS CLI v2 signed in to the account, Terraform ≥ 1.10, `jq`, `gh` signed in to `specshield-io`.

1. **Infrastructure.** In a checkout of `specshield-io/ledgerline`:

   ```bash
   cd infra/envs/prod
   terraform init -backend-config=backend.hcl
   terraform plan    # adds the two AgentGate services; Ledgerline's db-bootstrap resources only move (no change)
   terraform apply
   ```

   The two ECS services start with the placeholder image tag `initial`, which does not exist, so their tasks fail to
   start until the first deploy (step 4). That is expected.

2. **Database roles and database.** Still in the Ledgerline checkout:

   ```bash
   scripts/aws/db-bootstrap.sh agentgate_db_bootstrap
   ```

   Idempotent. It creates `agentgate_owner`, `agentgate_app`, the group `agentgate_runtime` and the database, with the
   passwords Terraform generated in SSM (`/agentgate/prod/*`).

3. **GitHub variables** for this repository's `Deploy` workflow:

   ```bash
   terraform output -json agentgate_github_actions_variables \
     | jq -r 'to_entries[] | "\(.key) \(.value)"' \
     | while read -r name value; do gh variable set "$name" --body "$value" -R specshield-io/agentgate; done
   ```

   No AWS keys are stored: the workflow assumes each service's deploy role with GitHub's OIDC token, accepted only for
   `main` of this repository.

4. **Deploy.** Actions → Deploy → Run workflow (on `main`). It builds both images, deploys the authorization server
   first, then the app, and smoke-tests each: the issuer and signing keys; `/api/v1/meta` reporting this commit, the
   Protected Resource Metadata naming the authorization server, and `POST /mcp` without a token answering 401. From
   then on every push to `main` that passes CI deploys by itself, and a failed deploy rolls back.

5. **Check by hand.** Open https://agentgate.labs.specshieldlab.com, sign in as `cedar.supervisor` with the password
   shown on the login page, and look at the board. Then connect an MCP client to
   `https://agentgate.labs.specshieldlab.com/mcp` (README section 5) and read FS-1099.

6. **Monitoring.** In the Ledgerline checkout set `agentgate_live = true` in `infra/monitoring/terraform.tfvars` and
   apply that stack: the two AgentGate checks (health and the MCP endpoint) start and appear on the status page.

## Turn on the playground (later, optional)

It calls the Anthropic API from your account; the daily budget (`AGENTGATE_PLAYGROUND_DAILY_BUDGET_USD`, default
US$1.00) stops runs once it is spent, and Turnstile and per-visitor limits apply.

1. Create two SecureString parameters (values never in git or Terraform state): the Anthropic API key, and a new random
   playground client secret; and set the authorization server's copy of that secret to its BCrypt hash, prefixed
   `{bcrypt}`, in `/agentgate-auth/prod/playground-client-secret`.
2. In `infra/envs/prod/main.tf`, module `agentgate`: set `AGENTGATE_PLAYGROUND_ENABLED = "true"`, the token URI
   (`https://auth.labs.specshieldlab.com/oauth2/token`), the Turnstile site key, and map `ANTHROPIC_API_KEY`,
   `AGENTGATE_PLAYGROUND_TOKEN_CLIENT_SECRET` and `AGENTGATE_TURNSTILE_SECRET` to the parameters as operator secrets.
3. `terraform apply`, then run the Deploy workflow (a new task definition takes effect on the next deploy).

## Operations

- **Logs:** CloudWatch `/ecs/agentgate` and `/ecs/agentgate-auth` (14 days).
- **Restarting the authorization server** signs everyone out and rotates its signing key; tokens issued before stop
  working. Clients sign in again.
- **Data:** all three demo companies reset nightly at 03:00 UTC; `demo-public` every hour.
- **Kill switch:** a supervisor of each company can turn agent access off in the portal; it takes effect within a
  second.
