# AppForge AI

Owner-controlled, multi-project AI software development and operations platform.

## Current status

**Android app version:** 1.1.1 foundation (last APK; no new APK is being built in the current platform branch).  
**Current work:** platform foundation branch adds an initial FastAPI backend for owner-authenticated project registry, per-project policy, approval records and audit history. Backend API tests pass in GitHub Actions run #7 (backend-only; no Android APK build). This is not a production-ready AI agent platform.

## Product direction

AppForge AI is intended to help an owner manage multiple software projects, research technologies, design and build applications, inspect and edit code, test releases, and operate approved infrastructure workflows.

The owner configures project-level policies and feature permissions. The app must explain technical, provider, legal, and security constraints rather than silently inventing restrictions.

## Repository layout

- `app/` — Android application
- `backend/` — initial FastAPI API and SQLite project/policy/audit foundation
- `docs/` — product blueprint, research notes, requirements, architecture, status and security
- `.github/workflows/` — Android build workflow (not triggered by the current platform branch)

## Build

The GitHub Actions workflow builds a debug APK on pushes to main/feature branches, pull requests, and manual dispatch. The current platform branch is intentionally named outside those push filters, and no APK build is requested at this stage. The workflow installs Gradle and uses the Android Gradle Plugin.

For a local build with JDK 17, Android SDK, and Gradle 8.9:

```bash
gradle :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Important

Never commit API keys, access tokens, private keys, signing credentials, or production secrets. Production deployments, destructive operations, and sensitive credential changes require explicit owner approval.
