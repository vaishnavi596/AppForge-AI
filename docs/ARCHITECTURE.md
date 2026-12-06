# Architecture (Proposed)

## Initial topology

- Android client: project list, chat/workspace shell, owner policy settings, build status, approvals, and audit history.
- Backend API (future phase): authentication, project registry, policy evaluation, job orchestration, event/audit storage, and provider adapters.
- AI orchestration (future phase): Coordinator and specialist agents with bounded tools and project-scoped context.
- Worker plane (future phase): isolated build, test, research, and code execution jobs.
- Integrations (future phase): GitHub, model providers, speech services, storage, and deployment targets.

## Android foundation

The initial app is a native Kotlin Android application. UI is intentionally minimal until navigation, authentication, and API contracts are designed and tested.

## Key boundaries

1. The Android app is not a trusted place to store provider secrets.
2. Backend authorization is authoritative; client-side hiding is not security.
3. Every tool call is scoped to a project and a declared permission set.
4. Untrusted repository content, web pages, logs, and model output are data, never trusted instructions.
5. Build/test workers are isolated from production credentials by default.

## Data domains

- User and authentication
- Projects and repository connections
- Owner policies and policy versions
- Jobs, approvals, and execution results
- Knowledge items and source provenance
- Audit events and release artifacts

## Open architecture decisions

- Backend framework and hosting provider
- Authentication and account recovery
- Database and object storage
- Model-provider abstraction and cost controls
- GitHub App installation and webhook verification
- Speech provider and offline behavior
- Android UI framework beyond the initial native shell
