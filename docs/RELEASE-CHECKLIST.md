# Release checklist — Qunswer 0.2.3

## Build and installation
- [ ] Confirm Android Gradle build succeeds in GitHub Actions
- [ ] Verify debug APK uses the stable test-only signing key fingerprint documented in the build output
- [ ] If upgrading from the old ephemeral debug signature, export backup, uninstall old APK once, then install 0.2.3
- [ ] Verify 0.2.3 can be installed as an in-place update over a previous 0.2.3 debug build without package-signature conflict
- [ ] Keep production release signing separate from the public test-only debug key

## Profile, voice and backup
- [ ] Verify profile name, company and text persist after force-stop/reboot
- [ ] Verify save button success and failure states
- [ ] Verify English text preview: English greeting, user message, English sign-off
- [ ] Verify Arabic text preview: Egyptian Arabic greeting, message and sign-off
- [ ] Verify a female `ar-EG` voice is selected when the installed TTS engine exposes one; record the fallback voice otherwise
- [ ] Verify speech-speed slider from 0.5× to 2.0× and persistence after app restart
- [ ] Verify imported audio plays alone with no added speech
- [ ] Verify Text / Audio mode toggle retains the saved recording and is placed beside Finish
- [ ] Verify microphone permission is requested only after tapping Record
- [ ] Verify recording finalization, private storage persistence and playback lifecycle
- [ ] Verify export ZIP includes audio mode, speech rate, auto-answer delay and history
- [ ] Verify import restores settings but leaves automation OFF

## Telecom and notifications
- [ ] Request ROLE_DIALER on Android 10+ and confirm Android accepts Qunswer as default phone app
- [ ] Test ACTION_DIAL and outgoing dial pad
- [ ] Test incoming call UI while locked, screen on, app foreground, and after process recreation
- [ ] Confirm app does not need to remain open; Telecom binds the default InCallService
- [ ] Verify incoming call notification has Answer and Decline actions
- [ ] Verify ongoing call notification has End call action
- [ ] Verify full-screen call UI on Android 13, 14, 15 and newer where available
- [ ] Verify notification tap and action buttons do not crash the app
- [ ] Test configurable auto-answer delay at 3, 10 and 60 seconds with Automation ON and OFF
- [ ] Test Answer/Decline during countdown; manual action must cancel auto-answer
- [ ] Test Mute, End call and elapsed timer
- [ ] Verify call history has direct Call and WhatsApp actions and that international numbers open correctly

## OEM matrix
- [ ] Samsung One UI: locked screen, battery unrestricted, sleeping apps
- [ ] Xiaomi / Redmi / POCO HyperOS or MIUI: autostart, no restrictions, lock in Recents
- [ ] OPPO / realme / OnePlus: auto launch and background activity
- [ ] vivo / iQOO: background power and auto-start
- [ ] Huawei / HONOR: App launch management and background run
- [ ] Google Pixel: app battery usage and full-screen intent
- [ ] Sony: background activity and battery optimization
- [ ] Nokia / HMD: battery optimization and background restrictions
- [ ] Dual-SIM, call waiting, Bluetooth and wired headset tests

## Production limitations and release
- [ ] Confirm no personal data is uploaded to GitHub/Cloudflare
- [ ] Select SIP/PBX provider and configure server-side announcement, hang-up-after-playback + 3 seconds and webhooks
- [ ] Prove caller-audible audio path on two phones and multiple supported networks
- [ ] Implement WhatsApp Business Platform on a secured backend or retain manual WhatsApp handoff
- [ ] Review Play policy, privacy policy, Data safety and permissions
- [ ] Create signed AAB using a private production keystore; never use the debug keystore
