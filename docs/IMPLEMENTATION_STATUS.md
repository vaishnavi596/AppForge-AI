# Implementation Status — 2026-12-06

This file distinguishes code present from functionality actually integrated and verified.

| Area | Status | Evidence / gap |
|---|---|---|
| Android shell | Implemented previously | Foundation APK was built and manually opened on Android 16. Version 1.2.0 adds an on-device App Doctor: startup crash capture, local storage/preferences/project checks, and a sanitized copyable report; awaiting Android CI and phone verification. |
| Selectable/copyable report | Implemented previously; expanded in 1.2.0 | Doctor report includes device/app metadata, local checks, and the most recent captured uncaught app crash; sensitive-looking values are redacted. It does not inspect server logs or remote backend health. |
| Local project list | Prototype | Device-local create/select only; not server-synced or repository-aware. |
| Local owner switches | Prototype | Four local switches; not authoritative security policy. |
| Local task planner | Prototype | Rule-based outline, not an AI agent. |
| Backend API | Initial foundation verified | FastAPI project/policy/audit/task-intake/knowledge endpoints, project rename/pagination/archive/restore, paginated/filterable job/audit/approval queues, paginated knowledge and policy-version lists, and a truthful authenticated capability manifest; archived-project mutation guards, paginated/status-filtered task queue and conditional cancellation; strict request schemas reject unknown fields; recursive audit redaction covers nested camelCase secret keys; migration-safe indexes support common project, audit, approval, job, knowledge and policy-version queries. 40 tests passed in GitHub Actions run #47 (0 failures; one upstream dependency deprecation warning). |
| Owner authentication | Development foundation only | Single environment bearer token; replace with OIDC/MFA before production. |
| Policy engine | Initial backend code; backend tests pass | Deny-by-default unknown actions; critical actions require approval; immutable policy history and restore-as-new-version API. No external action executor. |
| Approval queue | API record/decision endpoints added; backend tests pass | Owner decision can be recorded; it never executes the underlying operation. No mobile approval UI or worker execution yet. |
| GitHub integration | Webhook intake foundation only | HMAC-SHA256 signature verification, 1 MB payload cap, delivery-id replay deduplication and metadata-only audit endpoint are implemented; run #16 covers signature/replay tests. Signed installation-created/deleted/suspended/unsuspended and repository-added/removed webhook events now sync installation and repository metadata. GitHub App registration, installation-token minting, live GitHub API calls, repository checkout/read/write and PR flow remain unimplemented. |
| AI coordinator/model providers | Text-only task planning foundation implemented and backend-tested | Optional server-side OpenAI adapter; strict plan schema, fixed HTTPS endpoint, redirect denial, timeout/response cap, project `ai.plan` policy, persisted untrusted plans, per-project UTC daily budget and usage endpoint. No tools, repository access, code execution or autonomous agents. |
| Code editing/build workers | Not implemented | No isolated worker or repository mutation executor. |
| Research/knowledge | Source-provenance record API added; backend tests pass | Manual source-attributed entries only; no automatic crawler, verification, deduplication or scheduler. |
| Voice/visual studio | Not implemented | No speech or visual preview integration. |
| Server operations | Not implemented | No SSH, terminal or deployment integration. |
| Web dashboard | Not implemented | No web client. |
| Production security/operations | Not implemented | No OIDC, managed DB, secret manager, tenant model, monitoring or disaster recovery. |

## Latest verification

- GitHub Actions: [Backend Tests run #47](https://github.com/vaishnavi596/AppForge-AI/actions/runs/47652625739) — success, 40 passed, 0 failed; 1 upstream dependency deprecation warning. Runs #44–#46 exposed and helped fix the missing provider-readiness helper and policy-check ordering before this successful run. Workflow has per-branch concurrency cancellation and a 10-minute job timeout.
- Webhook intake verifies signatures, deduplicates delivery IDs, syncs only installation/repository metadata, and does not retain payload bodies, mint tokens, execute workflows, or read/write repository contents.
- Android 1.2.0 Doctor diagnostics build is triggered from `feature/doctor-diagnostics-v1.2.0`; verify the run and artifact before phone testing.

## Important
AI task planning is optional and backend-only. No provider credentials are configured by this code change; live model availability depends on deployment secret configuration.\n\nNo item should be marked complete merely because it is described in documentation or has a screen. Mark it complete only after implementation, relevant tests, and evidence. The platform branch intentionally does not trigger the Android build workflow.
