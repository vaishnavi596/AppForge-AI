# AppForge AI — Master Blueprint

## Vision

Build an owner-directed AI software factory and operations console that can manage multiple independent projects, help create software from idea to release, and support ongoing maintenance. Android is the first control surface; a web dashboard and additional clients may follow.

## Core principles

1. **Owner-directed configuration:** the owner configures project capabilities, budgets, approval requirements, and workflow preferences.
2. **Transparent constraints:** distinguish owner policy, technical capability, provider quota, legal obligation, and security safeguards. Explain the reason for every blocked action.
3. **Project isolation:** project files, credentials, memory, permissions, and audit history remain separated by default.
4. **Human control:** production deployment, destructive changes, secret rotation, and data deletion require explicit approval.
5. **Verifiable work:** changes are tested, logged, reviewable, and reversible where practical.
6. **No false autonomy claims:** background tasks, continuous learning, and self-improvement operate only when configured services, compute, access, and budgets are available.

## Product capabilities

### Project management
- Manage multiple existing and new projects, each with its own repository, requirements, environment, permissions, and history.
- Initial intended projects include Global TV Hub and Portfolio V3/CR; connect their repositories separately before making changes.
- Analyze project structure, framework, dependencies, screens, APIs, database, build setup, and known gaps.

### AI coordination
- A Coordinator delegates to specialist roles: Project Manager, Researcher, Architect, UI/UX, Developer, Database/API, QA, Security, and Server Operations.
- Support multiple model providers through adapters; expose model availability, cost, quota, and capability differences.
- Hindi, English, and Hinglish input/output; text first, then voice and visual interaction.

### Research and knowledge
- Search official documentation, repositories, technical references, and market/competitor sources.
- Store source, retrieval date, confidence, project applicability, and version history with knowledge entries.
- Detect stale or duplicate entries and propose updates.
- Test new tools and skills in isolated environments before enabling them.
- Keep knowledge updates separate from tool/skill upgrades and core application/model upgrades.

### App creation and visual studio
- Turn an idea into requirements, user flows, architecture, UI concepts, frontend, backend, database, and API plans.
- Offer mockups and design alternatives, preview builds, screenshots, recordings, and visual comparisons.
- Provide an interactive editor only after a safe preview/edit architecture is implemented.

### Code engineering
- Search and explain code; make multi-file changes; add/remove features; refactor; fix bugs; manage dependencies; write docs and reviews.
- Show diffs, tests, affected files, and rollback path before applying consequential changes.

### Quality assurance
- Unit, integration, end-to-end, UI, visual regression, API, database, security, performance, and Android compatibility testing.
- Compare requirements with observed implementation; produce pass/fail reports and evidence.
- Never claim a test passed unless it actually ran and its result is recorded.

### Server operations
- Secure connections, terminal workflows, command explanation, file inspection, logs, service health, database backup/restore, builds, deployment, monitoring, and cost visibility.
- Run commands in short-lived isolated environments with scoped credentials and resource/network limits.
- Require explicit approval for destructive commands and production changes.

### GitHub and release management
- Repository connection, branch/commit/PR workflows, code review, CI checks, release artifacts, history, and rollback planning.
- Use least-privilege GitHub permissions and never embed tokens or private keys in an APK.

## Owner-Controlled Policy System

Policy is configurable per project and globally. The owner can define allowed capabilities, denied capabilities, approval gates, budgets, environments, and schedules.

Policy decisions must record:
- requested action and project;
- applicable policy and policy version;
- decision (allow, deny, or require approval);
- explanation and any alternative;
- actor, timestamp, and execution result.

The interface must distinguish:
- owner-configured restrictions;
- technical or environment limitations;
- external provider/model limits and quotas;
- legal obligations;
- non-bypassable security controls protecting credentials, user data, and production systems.

The owner can change ordinary product/workflow policies. No setting may silently disable auditability, expose secrets, or authorize destructive/production actions without the defined approval flow.

## Delivery approach

Ship small, testable increments. V1.0 establishes the Android shell, project/policy foundations, architecture documentation, and CI. Subsequent versions add integrations and agent workflows behind explicit feature flags and tests.
