# AppForge AI

Owner-controlled, multi-project AI software development and operations platform.

## Current status

**Android app version:** 1.2.0 Doctor diagnostics test build (pending CI/device verification).  
**Current work:** platform foundation branch adds an initial FastAPI backend for owner-authenticated project registry, per-project policy, approval records and audit history. Backend API foundation is included from `platform/complete-system-foundation`; latest backend test run #49 succeeded. The Android 1.2.0 branch adds on-device crash capture and a copyable Doctor report; the new APK is built separately by the Android workflow. This is not a production-ready AI agent platform.

## Product direction

AppForge AI is intended to help an owner manage multiple software projects, research technologies, design and build applications, inspect and edit code, test releases, and operate approved infrastructure workflows.

The owner configures project-level policies and feature permissions. The app must explain technical, provider, legal, and security constraints rather than silently inventing restrictions.

## Repository layout

- `app/` — Android application
- `backend/` — initial FastAPI API and SQLite project/policy/audit foundation
- `docs/` — product blueprint, research notes, requirements, architecture, status and security
- `.github/workflows/` — Android build workflow (not triggered by the current platform branch)

## Build

The GitHub Actions workflow builds a debug APK on pushes to main/feature branches, pull requests, and manual dispatch. The `feature/**` branch push triggers the Android build and uploads a debug APK artifact. The workflow installs Gradle and uses the Android Gradle Plugin.

For a local build with JDK 17, Android SDK, and Gradle 8.9:

```bash
gradle :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Important

Never commit API keys, access tokens, private keys, signing credentials, or production secrets. Production deployments, destructive operations, and sensitive credential changes require explicit owner approval.
