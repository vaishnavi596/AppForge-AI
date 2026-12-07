# AppForge AI

Owner-controlled, multi-project AI software development and operations platform.

## Current status

**Version:** 1.4.0  
**Status:** Android app with a dark compact UI and a 4-layer answer chain: (1) own rule book (BOT KING report check, known questions) → (2) own memory of saved answers → (3) free web look-up (DuckDuckGo / Wikipedia) → (4) AI (Gemini free tier; Claude later). The AI key is pasted once in the app and kept in the Android Keystore - never in the APK or the repository. 1.4.0 adds a read-only BOT KING watch (server report via mobile + PIN session, GitHub CI runs, recent fixes saved into the app memory, work-log tail) and sends that context with BOT KING questions to the AI. GitHub editing and server commands are not implemented yet.

## Product direction

AppForge AI is intended to help an owner manage multiple software projects, research technologies, design and build applications, inspect and edit code, test releases, and operate approved infrastructure workflows.

The owner configures project-level policies and feature permissions. The app must explain technical, provider, legal, and security constraints rather than silently inventing restrictions.

## Repository layout

- `app/` — Android application
- `docs/` — product blueprint, requirements, architecture, security and roadmap
- `.github/workflows/` — automated Android build

## Build

The GitHub Actions workflow builds a debug APK on pushes, pull requests, and manual dispatch. The workflow installs Gradle and uses the Android Gradle Plugin.

For a local build with JDK 17, Android SDK, and Gradle 8.9:

```bash
gradle :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Important

Never commit API keys, access tokens, private keys, signing credentials, or production secrets. Production deployments, destructive operations, and sensitive credential changes require explicit owner approval.
