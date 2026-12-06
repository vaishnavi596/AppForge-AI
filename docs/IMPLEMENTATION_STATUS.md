# Implementation Status — 2026-12-06

This file distinguishes code present from functionality actually integrated and verified.

| Area | Status | Evidence / gap |
|---|---|---|
| Android shell | Implemented previously | Foundation APK was built and manually opened on Android 16. |
| Selectable/copyable report | Implemented previously | Text selection and explicit report-copy action are in Android source. |
| Local project list | Prototype | Device-local create/select only; not server-synced or repository-aware. |
| Local owner switches | Prototype | Four local switches; not authoritative security policy. |
| Local task planner | Prototype | Rule-based outline, not an AI agent. |
| Backend API | Code added on platform branch; unverified | FastAPI project/policy/audit/task-intake/knowledge endpoints; backend API tests pass in GitHub Actions run #7. |
| Owner authentication | Development foundation only | Single environment bearer token; replace with OIDC/MFA before production. |
| Policy engine | Initial backend code; backend tests pass | Deny-by-default unknown actions; critical actions require approval; immutable policy history and restore-as-new-version API. No external action executor. |
| Approval queue | API record/decision endpoints added; backend tests pass | Owner decision can be recorded; it never executes the underlying operation. No mobile approval UI or worker execution yet. |
| GitHub integration | Not implemented | GitHub App registration, OAuth, webhooks, repository read/write and PR flow remain. |
| AI coordinator/model providers | Role catalogue and task intake API added; backend tests pass | Requests are stored as awaiting_provider; no model is connected and no agent executes. |
| Code editing/build workers | Not implemented | No isolated worker or repository mutation executor. |
| Research/knowledge | Source-provenance record API added; backend tests pass | Manual source-attributed entries only; no automatic crawler, verification, deduplication or scheduler. |
| Voice/visual studio | Not implemented | No speech or visual preview integration. |
| Server operations | Not implemented | No SSH, terminal or deployment integration. |
| Web dashboard | Not implemented | No web client. |
| Production security/operations | Not implemented | No OIDC, managed DB, secret manager, tenant model, monitoring or disaster recovery. |

## Important
No item should be marked complete merely because it is described in documentation or has a screen. Mark it complete only after implementation, relevant tests, and evidence. The platform branch intentionally does not trigger the Android build workflow.
