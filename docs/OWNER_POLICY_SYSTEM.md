# Owner-Controlled Policy System

## Goal

Let the owner configure what AppForge AI may do for each project, without hidden product-level feature locks. A policy decision must be visible and explainable.

## Policy dimensions

- Capabilities: repository read/write, code edit, build, test, research, server read, server command, deploy, release.
- Scope: global defaults, project overrides, repository, branch, environment, and resource.
- Decision: allow, deny, or require approval.
- Limits: budget, runtime, concurrency, network destinations, and schedule.
- Approval: owner identity, action summary, affected resources, expiry, and confirmation.
- Exceptions: time-limited, scoped, logged, and revocable.

## Precedence

1. Legal obligations and platform/provider constraints are disclosed accurately.
2. Security controls protecting credentials, personal data, and production integrity remain enforced.
3. Owner global policy sets defaults.
4. Project policy may narrow or broaden ordinary workflow permissions within the safe execution boundary.
5. A one-time approval authorizes only the described action and scope.

## Example policy (illustrative only)

```json
{
  "policyVersion": 1,
  "projectId": "example-project",
  "capabilities": {
    "repository.read": "allow",
    "repository.write": "require_approval",
    "build.run": "allow",
    "test.run": "allow",
    "server.production.deploy": "require_approval",
    "data.delete": "require_approval"
  },
  "limits": {
    "maxJobMinutes": 30,
    "monthlyBudget": null
  }
}
```

A null budget means no owner-defined numeric budget in this example; it does not mean external providers offer unlimited service.

## Required UX

For every denied or approval-required action, show the exact policy rule, scope, reason, and next step. Do not present provider quotas or technical failures as owner policy. Show policy version and provide an audit trail for edits.

## Security invariants

No policy may cause secrets to be displayed or embedded in client builds, bypass authentication, disable audit records, or silently authorize destructive/production actions. Any change to these invariants requires a separately reviewed security design, not a casual toggle.
