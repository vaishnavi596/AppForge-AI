# AppForge AI — Technical Research Notes

Research reviewed: 2026-12-06. This is architecture research, not a claim that the referenced services have been integrated.

## 1. Android client architecture
**Decision:** move away from a single large Activity and local-only SharedPreferences as the long-term source of truth. Use UI, domain and data layers; repositories own data access; UI state flows one way from data to UI.

Android's official architecture guidance recommends at least UI and data layers, an optional domain layer, repositories as the data access boundary, and a single source of truth. The current MainActivity is a foundation prototype and should be decomposed before major feature growth.

Sources:
- Android Developers, Guide to app architecture: https://developer.android.com/topic/architecture
- Android Developers, Architecture recommendations: https://developer.android.com/topic/architecture/recommendations

## 2. Backend API and identity
**Decision:** the backend is authoritative for project access and policy decisions. The mobile client must not contain provider secrets or be trusted to enforce permissions. The current backend slice uses an environment-supplied owner bearer token only as a temporary single-owner development gate; it is not production identity.

**Next design:** OIDC authorization-code flow with PKCE for the Android public client, short-lived access tokens, refresh/session rotation, MFA for owner-sensitive operations, and server-side authorization on every project resource.

Source:
- FastAPI, OAuth2/JWT security tutorial: https://fastapi.tiangolo.com/tutorial/security/oauth2-jwt/

## 3. GitHub integration
**Decision:** use a GitHub App rather than embedding a personal access token in the APK. Request minimum repository permissions. Keep the app private key on the backend secret store. Mint short-lived installation tokens scoped to selected repositories and permissions. Keep read-only inspection separate from write/PR/deploy capabilities.

Sources:
- GitHub Docs, Authenticating with a GitHub App: https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app
- GitHub Docs, Choosing permissions for a GitHub App: https://docs.github.com/en/apps/creating-github-apps/registering-a-github-app/choosing-permissions-for-a-github-app
- GitHub Docs, Installation access tokens: https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-an-installation-access-token-for-a-github-app

### Implemented webhook boundary (limited foundation)
The current backend webhook endpoint verifies GitHub's `X-Hub-Signature-256` using a runtime-only `GITHUB_WEBHOOK_SECRET`, caps request bodies at 1 MB, deduplicates by `X-GitHub-Delivery`, and stores delivery/event/action metadata plus installation lifecycle and selected repository metadata from signed installation webhooks. It deliberately does not retain payload bodies, mint installation tokens, call GitHub APIs, or execute repository workflows. This is not a GitHub App installation or repository integration; those require App registration, least-privilege permissions, installation-token minting, and explicit approval-gated write paths.

## 4. API security
**Decision:** every route accepting a project identifier must verify identity and project-level authorization. Apply request validation, rate limits, bounded resource use, audit records, and SSRF-safe outbound networking. Repository files, web pages, logs and model output are untrusted data, not system instructions.

Threats explicitly included:
- Broken object-level authorization
- Broken authentication
- Broken object-property/function-level authorization
- Unrestricted resource consumption
- Server-side request forgery
- Security misconfiguration
- Unsafe consumption of third-party APIs

Source:
- OWASP API Security Top 10 (2023): https://owasp.org/www-project-api-security/

## 5. Execution architecture
Never execute generated code, shell commands or build scripts inside the API process. The API creates scoped jobs; isolated, short-lived workers run them with CPU/memory/time/network limits and no production credentials by default. Sensitive operations pause for explicit approval. Every job stores input provenance, policy version, tool/model version, logs, artifacts, test results and rollback metadata.

## 6. Model/provider strategy
Use provider-neutral adapters, capability discovery, budget/rate-limit tracking, model version recording, structured outputs and fallback rules. Provider quotas and legal/platform limits are displayed separately from owner-configured policy. No provider is selected or connected until credentials and cost controls are configured.

## 7. Research and continuous learning
Knowledge entries must include source URL, publisher, retrieval timestamp, software/model version, confidence, project applicability and review/expiry date. New skills/tools are proposed, scanned and evaluated in disposable sandboxes; they cannot silently modify the production core or grant themselves permissions.

## 8. Release gate
The app is intentionally not being built in this research/implementation branch. Before a new APK is authorized, finish code review, backend unit/integration tests, Android refactor/API integration, dependency and secret scans, security review, and explicit owner acceptance of the feature checklist.
