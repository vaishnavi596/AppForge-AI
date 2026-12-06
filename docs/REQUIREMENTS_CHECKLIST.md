# Requirements Checklist

Status key: [ ] not implemented, [~] initial code/prototype exists but is not fully integrated or verified, [x] implemented and verified. Documentation alone never counts as implementation.

## A. Project management
- [ ] Android control app and web dashboard
- [~] Multiple separate projects (Android local prototype and backend registry; backend project rename, pagination, archive/restore APIs added and covered by passing backend API tests; full tenant isolation not complete)
- [ ] Manage Global TV Hub and Portfolio V3/CR after their repositories are connected
- [ ] Create new apps from scratch
- [~] Per-project settings and policy/audit API foundation added; project metadata lifecycle endpoints added; environment management and verified authorization remain

## B. AI and language
- [ ] Hindi voice commands
- [ ] English voice commands
- [ ] Hinglish and mixed technical language
- [ ] Hindi/English spoken responses
- [ ] Text, voice, and visual interaction modes
- [~] Backend AI text-only task planner with optional OpenAI adapter, strict output validation, project policy and per-project daily budget; mobile app still has only a local rule-based outline; no autonomous agents or tool execution

## C. Research and knowledge
- [ ] Configurable background research when service, compute, and budget are available
- [ ] Track technology, frameworks, libraries, tools, and AI model changes
- [ ] Research official documentation and source code
- [ ] Verified knowledge base with source provenance
- [ ] Learn and test new skills/tools in isolation
- [ ] Self-evaluation and improvement proposals
- [ ] Knowledge history, deduplication, and stale-information detection

## D. App creation and design
- [ ] Analyze ideas and requirements
- [ ] Market and competitor research
- [ ] UI/UX design and alternative concepts
- [ ] Live preview/emulator workflow
- [ ] Screenshots and screen recordings
- [ ] Visual editor and design comparison
- [ ] Frontend, backend, database, and API generation

## E. Code engineering
- [ ] Code search and analysis
- [ ] Multi-file code editing
- [ ] Add and remove features
- [ ] Bug detection and assisted fixes
- [ ] Dependency and framework management
- [ ] Documentation and code review

## F. Testing and verification
- [~] On-device App Doctor: local app/storage/preferences/project checks, uncaught crash capture, sanitized copyable report; does not yet inspect backend/server logs or remote integrations
- [ ] Unit, integration, and end-to-end tests
- [ ] UI and visual regression tests
- [ ] API and database tests
- [ ] Security and performance tests
- [ ] Requirements-versus-implementation verification
- [ ] Test reports with screenshots/evidence

## G. Server and command center
- [ ] Secure server connections
- [ ] Terminal and command builder
- [ ] Explain commands and request approval where required
- [ ] Server file manager
- [ ] Log analysis and service manager
- [ ] Database backup and restore
- [ ] Build and deployment workflows
- [ ] Server health and cost monitoring

## H. GitHub and release
- [~] GitHub integration (signed webhook intake, installation lifecycle metadata, and selected repository metadata sync; no GitHub App registration, installation token or repository API access yet)
- [ ] Branch, commit, and pull request workflows
- [ ] Code review and merge approval
- [ ] Automated build and test
- [ ] APK/AAB and web release artifacts
- [ ] Version history and rollback

## I. Security and reliability
- [ ] Secure secret storage; never package secrets in the APK
- [ ] Least-privilege permissions
- [ ] Isolated execution environments
- [ ] Approval for destructive commands
- [ ] Audit logs and backups
- [ ] Defenses for prompt injection and untrusted code/data
- [ ] Human approval for production release

## K. Backend platform foundation
- [x] Owner-authenticated API scaffold (single-owner development token; not production identity)
- [x] Project registry and per-project policy persistence (backend API tests pass)
- [x] Immutable policy version history and restore-as-new-version API (backend API tests pass)
- [x] Approval request records, owner decision records and audit history (backend API tests pass)
- [x] Task intake records, specialist-role catalogue and source-provenance knowledge records (backend API tests pass)\n- [~] Optional text-only AI planning API, strict response validation, policy gate, persisted plan records and per-project UTC daily usage budget (backend tests pass; no code execution or autonomous agents)
- [ ] Production identity (OIDC/PKCE/MFA), tenant isolation and managed database
- [ ] Approval UI, policy history/version rollback and execution workflow
- [~] Task intake, status inspection and pre-execution cancellation API; background queue, isolated workers and execution evidence remain

## J. Extensibility
- [ ] Plugin and tool system
- [~] One optional OpenAI text-planning adapter; provider-neutral multi-model routing is not implemented
- [ ] Cloud and local build options
- [ ] Scheduled maintenance
- [ ] Validated cross-project knowledge sharing
- [ ] Extensible modular architecture

## Current verified baseline (2026-12-06)
- Backend GitHub Actions run #47: 40 passed, 0 failed; one upstream Starlette/AnyIO deprecation warning remains.
- These tests verify the current backend API and mocked AI-planning boundary only; no live provider credentials are configured. They do not establish production identity, Android/backend integration, autonomous agents, GitHub repository access, or worker isolation.
- APK build and `main` merge are intentionally outside this milestone.

## Release acceptance

A checkbox is marked complete only after implementation, relevant automated/manual tests, and evidence are recorded. Planned or documented work remains unchecked.
