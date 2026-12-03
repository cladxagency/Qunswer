# Qunswer — Android + Website Starter

Qunswer is a privacy-first Android call-assistant project scaffold with a static product website.

## Important capability boundary

This package implements the Android app shell, local profile/settings storage, audio import, microphone recording, local playback, an Android default-dialer integration with an `InCallService`, a full-screen call UI, a dial pad, local call history capture, and backup import/export. It does **not** claim that a locally played audio file is audible to the other party on a cellular call.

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

## What is implemented in 0.2.1

- Profile name, company name and text message saved and verified in DataStore
- Automation preference saved and verified
- Audio import into private app storage and persistent selection
- Microphone recording and saved recording selection
- Unified preview: fixed English greeting + user message + English sign-off in text mode; selected recording alone in audio mode
- Android 10+ default phone app role request
- `ACTION_DIAL` activity and outgoing dial pad
- `InCallService` integration for Telecom-managed SIM calls
- Full-screen incoming / ongoing call UI with Answer, Decline, Mute, End call and elapsed timer
- Optional SIM auto-answer when Automation is ON: wait 10 seconds for manual Answer/Decline, then answer only if the call is still ringing
- Completed SIM call history written to Room
- Full-screen call notification and settings shortcut for Android 14+ access
- JSON backup export/import of profile, settings, audio and call history
- GitHub Actions debug APK workflow and signed release workflow template

## Not implemented / not certified yet

- Real-device verification of the 10-second SIM auto-answer behavior across supported Android/OEM devices
- Playing app-generated TTS or imported audio into the SIM caller's uplink
- SIP/PBX provider account and webhook integration (provider not selected yet)
- PBX automatic announcement playback and hang-up after playback
- Automatic WhatsApp Business Platform delivery
- Google Play policy approval
- Real-device and device/OEM compatibility certification

These are intentionally not represented as working features. See `docs/TELEPHONY-AND-WHATSAPP.md`.

## Current Android app scope

Qunswer 0.2.1 can request the default phone role and provides Android Telecom's incoming and ongoing call UI. The user must grant the role and notification/full-screen access. The app can manually answer, reject, mute and end calls and logs them locally. When the Automation switch is ON, it gives the user 10 seconds to answer or reject an incoming SIM call; if it remains ringing, Qunswer requests answer automatically. With Automation OFF, it never auto-answers.

The preview follows the requested sequence: `Welcome I'm {name} from {company} Company`, the saved message, then `Bye bye.`. If an imported or recorded audio file is selected, it plays by itself with no added speech. Both preview modes are local to the phone.

**Caller-audible announcements, automatic hang-up and WhatsApp sending still require a configured SIP/PBX provider and secured backend.** The selected provider has not yet been specified, so those server-side actions are not connected. Android's public SDK does not expose generic cellular uplink injection for third-party apps.
