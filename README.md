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

1. Download and extract `Qunswer-v0.2.4-OEM-CALL-UPDATE.zip` on your device/computer using the normal file manager.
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
- Keep the **production release** keystore and passwords private; never commit them. The separate `android/keystore/qunswer-debug.keystore` is intentionally public and test-only so GitHub Actions debug builds retain the same signing identity. Never use that debug key for a production release.
- A Google Play release should use an Android App Bundle (`.aab`) and Play App Signing.

## What is implemented in 0.2.2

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

## Current Android app scope — 0.2.3

Qunswer requests Android's default phone role and provides Telecom incoming/ongoing call UI. The user must grant the role and notification/full-screen access. Incoming-call notifications include Answer/Decline actions and ongoing notifications include End call. The call history has direct-call and WhatsApp handoff actions. A device-specific guide explains optional battery/background controls for major OEMs.

When Automation is ON, the configurable 3–60 second window (default 10 seconds) allows manual Answer/Decline before Qunswer requests auto-answer. Manual actions cancel the timer. With Automation OFF, it never auto-answers.

The preview follows the English sequence `Welcome I'm {name} from {company} Company`, the saved message, then `Bye bye.`. Arabic text uses an Egyptian Arabic greeting and sign-off with the user's message in Arabic; a female Egyptian voice is selected only when the installed TTS engine exposes one. If Audio mode is selected, the imported or recorded file plays alone. Both preview modes are local to the phone.

**Caller-audible announcements, automatic hang-up and WhatsApp sending still require a configured SIP/PBX provider and secured backend.** The selected provider has not yet been specified, so those server-side actions are not connected. Android's public SDK does not expose generic cellular uplink injection for third-party apps.


## Qunswer 0.2.3

Debug certificate SHA-256: `5B:8B:1B:3B:85:33:7B:8D:C1:7C:04:61:A4:72:7F:F1:74:FA:87:E5:8C:16:98:0E:5C:D0:C2:23:9D:E2:11:A8`.

- Adds a configurable auto-answer delay (3–60 seconds, default 10 seconds), persisted and included in backup exports.
- Adds explicit Text / Audio mode selection next to the recording Finish control. Imported and recorded audio is retained when switching back to text mode.
- Arabic text preview uses an Egyptian Arabic greeting and sign-off and requests the best installed `ar-EG` voice; it selects a female-labelled Egyptian voice when the installed TTS engine exposes one. Android TTS engines do not guarantee a female voice on every device.
- Adds call and WhatsApp actions to each call-history row. WhatsApp links use international phone format; Egyptian local mobile numbers are normalized to +20.
- Adds Answer / Decline actions to the incoming-call notification and an End call action while active. Full-screen call UI still depends on Android notification/full-screen permission and OEM policy.
- Adds manufacturer-specific guidance for background/battery settings. These settings are optional and must be changed by the user; Qunswer does not silently bypass OEM restrictions.
- Uses a stable, test-only debug signing key so subsequent GitHub Actions debug APK builds have the same signing identity. The key is public and must never be used for production release signing. The first install after switching from an older, differently signed debug APK may require uninstalling the old package after exporting its backup.

### Cellular audio limitation

A default dialer `InCallService` can manage Telecom call controls, but public Android APIs do not provide a supported way for an ordinary app to inject a custom recording or TTS stream into the cellular call uplink. Local preview audio is not heard by the remote caller. A caller-audible greeting followed by hang-up exactly three seconds after playback must be implemented through a SIP/PBX/IVR media path. No provider or credentials are configured in this project, so that behavior is not falsely marked as implemented.


## Qunswer 0.2.4

- Version code 6 / version name 0.2.4.
- Adds the browsable `tel:` route for dialer integration.
- Adds optional Contacts permission and an “unknown numbers only” auto-answer scope. The default remains all incoming calls; the auto-answer timer remains 10 seconds by default. Contact lookup fails closed if permission/query is unavailable.
- Places the Text/Audio switch and headphone-only local preview action alongside Finish.
- Adds shortcuts to install/manage system TTS voice data (for example Google or Samsung engines where installed). Voice gender and exact dialect remain dependent on the engine's installed voice catalog.
- Removes a duplicate date/time field from each call-history row.
- Adds optional appear-on-top settings shortcut. For incoming calls, Android full-screen call notifications remain the primary supported presentation mechanism; overlay access is not a bypass for Android background launch policy.
- Adds explicit build/device validation gates in `docs/RELEASE-CHECKLIST.md`.

**Build status:** this archive contains updated source, not a compiled APK. Gradle and Android SDK are unavailable in the current build environment. Run the included GitHub Actions `Android Build` workflow to produce the v0.2.4 debug APK. No physical-device verification is claimed.

**Install conflict note:** Android's “package conflicts with an existing package” commonly means an already-installed `app.qunswer.mobile` was signed with a different certificate. Android forbids an in-place update across signing identities. Export Qunswer's backup, uninstall that conflicting package, then install the new APK; future debug builds from this repository use the included stable debug key.
