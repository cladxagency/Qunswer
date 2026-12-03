# Qunswer — Android + Website Starter

Qunswer is a privacy-first Android call-assistant project scaffold with a static product website.

## Important capability boundary

This package implements the Android app shell, local profile/settings storage, audio import, microphone recording, local playback, local call-log data model, and a starter export/import workflow. It does **not** claim that a locally played audio file is audible to the other party on a cellular call.

Android's public Telecom APIs can manage calls for a properly implemented default dialer, but they do not provide a general-purpose public API to inject arbitrary media playback into the cellular uplink. A real production implementation of the requested "caller hears custom audio, call ends, then WhatsApp message is sent" must be validated on physical devices or moved to a PBX/SIP/VoIP call path.

WhatsApp automated sending is not implemented in this starter. Use WhatsApp Business Platform / Cloud API on a secured backend, or the manual WhatsApp chat handoff. Never place a permanent WhatsApp access token in the Android app or website.

## Project structure

- `android/` — Kotlin + Jetpack Compose Android project
- `website/` — static website for Cloudflare Pages
- `.github/workflows/android-build.yml` — builds a debug APK and uploads it as an Actions artifact
- `.github/workflows/android-release.yml` — manual signed release workflow; requires signing secrets
- `docs/` — deployment, device testing, privacy and Play Store checklists

## Build through GitHub UI (no Terminal / CMD)

1. Download and extract `Qunswer-Complete-Project.zip` on your device/computer using the normal file manager.
2. Create a new GitHub repository named `Qunswer` (empty repository, no README/license auto-generation).
3. Open the repository → **Add file → Upload files**.
4. Upload the extracted project contents (the folders `.github`, `android`, `website`, `docs`, plus root files). GitHub's web uploader does not unpack a ZIP archive; uploading only the ZIP leaves it as an archive in the repository.
5. Commit to the `main` branch.
6. Open **Actions** → allow workflows if GitHub asks → run `Android Build` or wait for the push-triggered run.
7. Open the successful workflow run → **Artifacts** → download `Qunswer-debug-apk`.
8. Extract the downloaded artifact ZIP and install `app-debug.apk` on an Android test phone. Enable installation from the source you used when Android prompts you.

## Cloudflare Pages setup

1. Open Cloudflare Dashboard → **Workers & Pages** → **Create** → **Pages** → **Connect to Git**.
2. Authorize GitHub and select the `Qunswer` repository.
3. Set production branch to `main`.
4. Set **Root directory** to `website`.
5. This is a static site: leave build command empty; set build output directory to `.` (or the root directory default if Cloudflare presents it that way).
6. Deploy. Later commits to `main` automatically redeploy the site.
7. After the first APK release, edit `website/config.js` and replace `GITHUB_REPOSITORY` with `OWNER/REPO`; commit the change. The Download APK button will point to the latest GitHub Release asset.

## Android build notes

- Package ID: `app.qunswer.mobile`
- App label: `Qunswer`
- Min SDK: 26
- Compile / target SDK: 36
- Java / Kotlin target: 17
- The debug workflow builds an installable debug APK, not a Play Store release.
- The signed release workflow builds a signed APK and AAB and requires GitHub repository secrets:
  - `ANDROID_KEYSTORE_BASE64` — Base64-encoded keystore file
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
- Keep the keystore and passwords private. Never commit them into the repository.
- A Google Play release should use an Android App Bundle (`.aab`) and Play App Signing.

## What is implemented now

- Profile name and company name stored locally with DataStore
- Master automation toggle stored locally
- Audio file picker and copy into app-private storage
- Microphone recording while the app is foregrounded
- Local audio preview / playback
- Room database schema for call history
- JSON backup export/import of profile, settings, and call-log rows
- Website download / Play Store placeholder states
- GitHub Actions debug APK workflow and signed release workflow template

## Not implemented / not certified yet

- Auto-answer of cellular calls
- Cellular uplink injection of a custom audio file
- Guaranteed programmatic call disconnect after an audio prompt
- Automatic WhatsApp sending
- Google Play policy approval
- Device/OEM compatibility certification

These are intentionally not represented as working features. See `docs/TELEPHONY-AND-WHATSAPP.md`.

## Recommended next engineering milestone

Implement and test a compliant default-dialer experience with `InCallService` and full incoming/ongoing call UI. In parallel, validate the required caller-audible audio path. If carrier audio injection is unavailable on the target devices, implement the customer-facing workflow on a SIP/PBX/VoIP provider that supports server-side announcements and call termination.

## Current Android app scope

The Android app now saves the profile and custom reply text together in DataStore and verifies the saved values. It also includes an on-device Text-to-Speech preview for the typed reply (Arabic or English, depending on the text), in addition to imported/recorded audio preview. The spoken preview is local to the phone.

**SIM auto-answer and playing the generated speech to the caller are not implemented in this build.** Android requires a fully qualified default Phone/Dialer app for `InCallService`; and ordinary third-party apps cannot capture or inject cellular call uplink audio using the privileged telephony audio paths. For reliable caller-audible announcements, use a carrier-supported announcement service or SIP/PBX/IVR route.
