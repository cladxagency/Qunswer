# Release checklist — Qunswer 0.2.5

## Build and signing
- [ ] Run GitHub Actions `Android Build` and confirm `:app:assembleDebug` succeeds.
- [ ] Download `Qunswer-v0.2.5-debug-apk` and install on a clean Android 8+ device.
- [ ] For an in-place update, the existing app must have the same package ID and signing certificate. If Android reports `package conflicts with an existing package`, export the in-app backup, uninstall the conflicting old package, then install this debug build. A differently signed package cannot be updated in place.
- [ ] Use a private production keystore for release builds; never use the included test debug key for production.

## Required physical-device tests
- [ ] Set Qunswer as the default phone app and verify the system role is held after reboot.
- [ ] With screen on, receive a SIM call; verify Telecom invokes `onBringToForeground()` and Qunswer incoming UI with Answer/Decline appears above the current app.
- [ ] With screen off and locked, receive a SIM call; verify full-screen notification permission, wake-up and Qunswer incoming UI.
- [ ] Test notification tap, Answer and Decline actions on Android 13, 14, 15 and 16 where available. Capture Logcat if the activity crashes.
- [ ] Verify auto-answer waits the configured delay (default 10s) and manual answer/reject cancels it.
- [ ] Test both auto-answer scopes: all incoming calls; unknown numbers only. Grant Contacts permission for the latter. If contact lookup fails, the implementation fails closed and does not auto-answer.
- [ ] Verify audio import, recording, Finish, Text/Audio switch plus local Save/Delete audio actions, speaker preview and TTS language installation/settings shortcuts.
- [ ] Verify call history shows the date/time once and call/WhatsApp actions work.
- [ ] Test Samsung, Xiaomi/Redmi, OPPO, realme, HONOR, Pixel, Sony, Huawei, vivo, OnePlus and Nokia devices separately; no single emulator certifies OEM behavior.
- [ ] Test custom DNS such as `dns.adguard.com`; app core call handling must not depend on advertising or tracking domains.

## Capability gates
- [ ] Do not claim custom voice is audible to the caller on a SIM call based on local preview.
- [ ] Caller-audible IVR requires a selected SIP/PBX/carrier provider, configured number routing, server-side media playback and a two-phone test.
- [ ] Verify provider hang-up is scheduled exactly 3 seconds after playback completion, including playback failure/timeout paths.

## Outstanding evidence
- This source package has not been built in this execution environment because Gradle and Android SDK are not installed here. The GitHub Actions workflow is the build gate.
- No physical OEM devices or SIM test calls were available in this environment.
