# App Doctor — Android 1.2.0

The Android App Doctor provides a privacy-conscious local diagnostic report for the AppForge client.

## Checks
- App package/version metadata can be read.
- App-private storage can be written and read.
- Owner preferences can be read.
- A selected local project exists.
- The latest uncaught exception captured by the app process is available, if one occurred.

## Crash capture
An uncaught-exception handler stores the most recent app crash stack trace in the app-private files directory. The report redacts common credential-shaped values before display/copy. The file is private to this app and is not uploaded automatically.

## Current limitations
The Doctor cannot read Android-wide logcat or other apps' data. It does not inspect backend/server logs, remote API health, GitHub Actions, or errors in other projects. Those require future authenticated integrations and explicit project/server connections. A passing local report is not proof that remote services are healthy.

## User workflow
Open **App Doctor – Error Scan / रिपोर्ट देखें**, review the report, tap **Doctor Report एक क्लिक में कॉपी करें**, and paste it into the ChatGPT conversation for analysis. Do not manually add passwords, API keys, access tokens, or other credentials.
