# AppForge AI

Owner-controlled, multi-project AI software development and operations platform.

## Current status

**Version:** 1.0 foundation (scaffold in progress)  
**Status:** Initial Android app scaffold and CI build pipeline. Product features are being implemented incrementally; this repository does not yet contain a production-ready AI agent platform.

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
