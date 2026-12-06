# AppForge AI Backend — Foundation API

This is an early backend foundation, not a production deployment.

## Included
- FastAPI service with public health endpoint.
- Owner bearer-token authentication for protected routes.
- SQLite project registry, per-project policy records, approval requests and audit events.
- Central policy evaluator. Unknown actions default to deny.
- Critical operations (production deploy, data deletion, secret rotation and server commands) always require explicit approval.
- Authorization responses explicitly state that they do not execute external work.

## Not included
AI text-only task planning is available through an optional server-side OpenAI configuration. It creates a bounded, validated plan only; it does not read repositories, call tools, edit code, run commands or deploy. GitHub App installation-token minting and read-only UTF-8 file access are available when server-side GitHub App credentials and verified installation metadata are configured. Repository write, branch/commit/PR creation, isolated workers, shell/SSH, deployment executor, voice, visual studio and scheduler are not connected.

## Local development
Use Python 3.11+ in an isolated virtual environment:

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
export APPFORGE_API_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(48))')"
export APPFORGE_DB_PATH="./data/appforge.db"
# Optional text-only AI planning; keep this key server-side.
export OPENAI_API_KEY=""
export OPENAI_MODEL="gpt-4o-mini"
export APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY="20"
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

Open /docs on the local service to inspect the OpenAPI contract. Do not expose this development server directly to the public internet.

## Tests
```bash
pip install -r requirements.txt
pytest -q
```

Backend CI runs the backend test suite only; it does not build an Android APK.

## Verification

Run `python -m pytest -q` from this directory. The latest recorded successful CI run is #40 (30 passed). Re-run the workflow after every backend change and inspect both its conclusion and test output.

## GitHub App read-only access boundary
- Set `GITHUB_APP_ID` and `GITHUB_APP_PRIVATE_KEY` only in backend secret storage. The App must be installed with **Contents: read-only** permission and send signed installation webhooks to populate the installation/repository allow-list.
- The backend creates short-lived App JWTs and installation tokens on demand; tokens are not persisted or returned to the mobile client.
- The read endpoint accepts only repositories recorded for an active installation, uses the fixed `api.github.com` host, denies redirects, and limits file responses to 1 MB of UTF-8 text.
- No repository writes, branches, commits, pull requests, shell execution or builds are enabled by this integration.

## AI task planning boundary
- Configure `OPENAI_API_KEY` and `OPENAI_MODEL` only in the backend runtime secret store; never in Android or source control.
- The adapter uses a fixed HTTPS endpoint, disables redirects, enforces a 30-second timeout and 1 MB response cap, and validates a strict JSON plan schema.
- Provider output is untrusted display data. It is not executed, passed to tools, or treated as approval to change code.
- Project policy action `ai.plan` defaults to allow for new projects and can be denied by the owner. Existing projects without this rule default to deny until their policy is updated.
- A per-project UTC-day plan budget defaults to 20 and is configurable from 1 to 1000 with `APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY`. Attempts reaching the provider consume budget even if the provider fails, preventing retries from bypassing cost controls. The authenticated `/v1/projects/{project_id}/ai-usage` endpoint reports usage.

## Production requirements
- Replace the single owner token with reviewed OIDC login/session flow and MFA.
- Put the service behind TLS, rate limiting, request-size limits and a hardened reverse proxy.
- Use managed PostgreSQL and encrypted backups for production.
- Store GitHub App private keys and provider credentials in a managed secret store; never in the Android app, repository, database audit payloads or logs.
- Add project membership/tenant authorization checks to every object route before supporting multiple owners.
- Add isolated ephemeral workers for untrusted repository code and tools.
- Add monitoring, retention policy, disaster recovery and independent security review.
