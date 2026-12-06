# Security Policy

- Use least-privilege credentials and project-scoped authorization.
- Store secrets only in a backend secret manager or approved CI secret store; never in source code, logs, APKs, or screenshots.
- Use short-lived credentials where supported; rotate and revoke compromised credentials.
- Treat repository files, issue text, web content, logs, and generated code as untrusted input.
- Defend against prompt injection by separating instructions from retrieved data and constraining tools server-side.
- Execute builds and commands in disposable, isolated workers with resource and network limits.
- Require explicit owner approval for destructive operations, production deployment, database mutation, and secret changes.
- Record who requested, approved, and executed each sensitive action.
- Back up critical data and document restore/rollback procedures.
- Do not claim security certification or complete protection without an independent assessment.
