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
No AI provider, GitHub App, repository checkout/write, shell/SSH, build worker, deployment executor, voice, visual studio or scheduler is connected yet.

## Local development
Use Python 3.11+ in an isolated virtual environment:

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
export APPFORGE_API_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(48))')"
export APPFORGE_DB_PATH="./data/appforge.db"
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

Open /docs on the local service to inspect the OpenAPI contract. Do not expose this development server directly to the public internet.

## Tests
```bash
pip install -r requirements.txt
pytest -q
```

Latest verified backend test run: GitHub Actions run #40 — 30 passed, 0 failed, with one upstream Starlette/AnyIO deprecation warning. This workflow runs backend tests only; it does not build an Android APK.

## Verification

Run `python -m pytest -q` from this directory. The latest recorded successful CI run is #40 (30 passed). Re-run the workflow after every backend change and inspect both its conclusion and test output.

## Production requirements
- Replace the single owner token with reviewed OIDC login/session flow and MFA.
- Put the service behind TLS, rate limiting, request-size limits and a hardened reverse proxy.
- Use managed PostgreSQL and encrypted backups for production.
- Store GitHub App private keys and provider credentials in a managed secret store; never in the Android app, repository, database audit payloads or logs.
- Add project membership/tenant authorization checks to every object route before supporting multiple owners.
- Add isolated ephemeral workers for untrusted repository code and tools.
- Add monitoring, retention policy, disaster recovery and independent security review.
