# Development Roadmap

All versions below are planned milestones, not claims of completed functionality.

## V1.0 — Foundation
- Native Android app shell
- Repository structure and CI debug APK build
- Product blueprint, requirements, architecture, and security documentation
- Owner-Controlled Policy System specification
- First project registry and policy data model design

## V1.1 — GitHub and project workspace
- Secure GitHub App/OAuth connection
- Project registry and repository inspection
- Branches, diffs, commits, pull requests, and CI status
- Project-scoped audit history

## V1.2 — AI and language
- Model-provider adapter
- Coordinator and initial specialist roles
- Hindi, English, and Hinglish text interaction
- Voice input/output after provider and privacy decisions

## V1.3 — Visual Studio
- Requirements-to-screen flows
- UI concepts, preview, screenshots, and comparison
- Visual editing with reviewable diffs

## V1.4 — QA and repair
- Test orchestration and evidence reports
- Bug triage and proposed code fixes
- Requirement coverage and regression checks

## V1.5 — Server operations
- Secure server connection management
- Isolated command execution
- Approval gates, logs, backups, and monitoring

## V1.6 — Research and knowledge
- Source-backed knowledge base
- Scheduled research within owner-set budgets
- Staleness checks and isolated tool evaluation

## V2.0 — Multi-project AI factory
- End-to-end project lifecycle orchestration
- Expanded specialist agents and validated cross-project knowledge
- Release, maintenance, and rollback workflows

## 2.48.0 (15 Dec 2026) — Gemini मुख्य AI, NVIDIA दूसरा
- मालिक को Google AI Plus का 1 साल का ऑफ़र। Gemini पहले (सवाल, कोड/CI/रिपोर्ट पढ़ने का टूल-रास्ता Gemini के OpenAI-संगत endpoint से, जवाब की दूसरी जाँच, सुधार-जाँच), NVIDIA दूसरा। एक बार `primary_nv` बंद होती है (`gem_primary_set`); बाद में सेटिंग के चिप (NVIDIA/Gemini/Claude) से बदल सकते हैं। "सभी मॉडलों से तुलना" NVIDIA ही। Claude मुख्य हो तो पुराना रास्ता।
- सेटिंग में "🔎 Gemini चाबी जाँचें": चाबी चलती है या नहीं, कौन से मॉडल (Pro)। Google AI Plus खाते का ऑफ़र है; API चाबी की सीमा AI Studio के प्रोजेक्ट से तय होती है।
## भविष्य (सुधार-सूची)
- मिनी पीसी (32 GB RAM) आने पर स्थानीय मॉडल "पहली सीढ़ी" (आसान/निजी सवाल), कठिन सवाल क्लाउड को। ताकत ऐप की अपनी समझ/नियम/मेमोरी से, सिर्फ़ RAM से नहीं।
