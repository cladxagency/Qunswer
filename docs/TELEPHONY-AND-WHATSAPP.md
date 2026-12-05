# Telephony and WhatsApp engineering decision

## Android call handling

Android's `InCallService` is the supported interface for an app that qualifies as the default phone app. The app must request `RoleManager.ROLE_DIALER`, handle `ACTION_DIAL`, and provide incoming-call and ongoing-call user interfaces. This is a substantial product responsibility, not a single permission.

`CallScreeningService` is not a substitute for an in-call service: it screens incoming calls and must respond within the system's screening deadline; it does not provide arbitrary call audio playback.

## Caller-audible voice prompt

Playing an audio file with `MediaPlayer`/`ExoPlayer` plays it through the phone's normal audio route. That is not equivalent to injecting the file into the cellular call's microphone/uplink. The Android public SDK does not provide a generic supported API for arbitrary third-party apps to route media playback into the cellular uplink.

Do not ship a feature labelled "caller hears this message" until a real two-phone test proves it on the supported device/SIM matrix. Do not use hidden APIs, audio loopback hacks, accessibility automation, or vendor-specific undocumented behavior as a general solution.

## Reliable alternative: SIP/PBX/VoIP

For predictable announcement playback:
1. Route the business number to a hosted PBX/SIP provider or supported carrier service.
2. Configure an IVR/announcement node to play the selected audio to the caller.
3. Configure the call flow to hang up after playback.
4. Use provider webhooks to notify a secured backend of caller number and call outcome.
5. Backend sends the WhatsApp message through WhatsApp Business Platform if the recipient has the required opt-in and the template/window rules are satisfied.
6. The Android app can manage profile, recordings, history and provider settings. Keep credentials server-side.

This approach may require number porting, call forwarding, a SIP trunk, provider subscription/minutes, and regional availability checks.

## WhatsApp

Do not embed permanent Cloud API tokens in the APK or website. A production Cloud API integration requires a Meta business setup, a WhatsApp Business Account, a registered sender number, token management, opt-in and template compliance. Business-initiated conversations outside the customer-service window generally require an approved template. The Android-only alternative is to open a prefilled `wa.me` conversation and let the user press Send.

## Acceptance criteria before claiming production readiness

- Caller on a second phone hears the exact selected recording at intelligible volume.
- Recording starts only after call is active, not during ringing.
- Call ends after the recording completes; test interruption, Bluetooth, speaker, wired headset and dual SIM.
- No emergency calls are intercepted or auto-answered.
- User can pause automation instantly.
- WhatsApp message delivery is verified by provider callback, not inferred from opening the app.
- Call logs and recordings remain local unless the user explicitly enables a cloud service.


## Qunswer 0.2.2 default dialer implementation

The Android app now declares an `InCallService`, an `ACTION_DIAL` activity and a full-screen call activity. On Android 10+, the user can explicitly grant the `ROLE_DIALER` role from the app. When Telecom binds the service, Qunswer displays incoming/ongoing call UI with answer, reject, mute and elapsed-time controls, and records completed calls in the local Room database.

When the Automation switch is ON, the service starts a 10-second window on an incoming ringing call. The Answer and Decline controls cancel that pending auto-answer; if the call is still ringing after the full 10 seconds, Qunswer calls Android Telecom `answer(0)`. With Automation OFF, no automatic answer is scheduled. This behavior is implemented in the app source but must be verified on physical devices and carrier/OEM combinations before production use.

The app posts a maximum-importance call notification with a full-screen intent for incoming calls only. The full-screen activity is configured to appear over the lock screen and wake the display. A short partial wake lock keeps the 10-second timer moving while the screen is off. On Android 14+, users may need to grant full-screen notification access in system settings; notification permission must also be enabled on Android 13+. The app shows a guided setup dialog and checks the state again when it returns from Android settings. If those permissions are denied, Android may show only a limited alert or suppress the notification UI. The notification channel ID was advanced so an existing installation receives the corrected channel importance instead of retaining the older channel configuration.

The written-message preview is sequenced as three TTS segments: `Welcome I'm {name} from {company} Company`, the saved user message, then `Bye bye.` The message segment uses Arabic TTS when Arabic script is detected; the fixed greeting and sign-off use English TTS. If an imported or recorded audio file is selected, preview plays that file alone and does not prepend or append speech. Clearing the selected audio returns to text mode.

**Still requires provider setup:** Qunswer's Android `InCallService` manages SIM call controls, but Android does not expose a supported public API for injecting arbitrary app audio into a cellular call's uplink. The caller-audible automatic announcement, automatic hang-up after playback and provider callbacks must be implemented in the chosen SIP/PBX service. No SIP provider has been selected or credentials configured in this project yet. Do not describe the local preview as caller-audible.

Real-device verification is still required for default-dialer role eligibility, lock-screen full-screen presentation, dual-SIM behavior, call waiting, Bluetooth/audio routes, manufacturer background restrictions and call history on the user's target phone.


### 0.2.2 additional fixes

- The incoming-call activity no longer finishes immediately when its first Compose snapshot is empty. It waits for Telecom's `onCallAdded` state publication, avoiding the cold-start race that produced a blank screen followed by an immediate close.
- The call notification's full-screen intent is sent only while the call is ringing; ongoing-call notification updates do not repeatedly attempt to reopen the full-screen UI.
- The 10-second countdown uses a temporary partial wake lock so `Handler` scheduling is not paused by device sleep during the manual-answer window. The lock is released on answer, reject, call state change, timeout or service destruction.
- Text-to-speech preview speed is adjustable from 0.5× to 2.0× and is stored in DataStore and backup archives.
- Call setup status is checked on app resume. Android permissions that require Settings approval are explained and opened through their official settings screen; the app does not attempt to silently grant them.
- The Android app itself has no internet/network permission and its call control, local settings, recordings and notification flow do not depend on DNS. Downloading cloud TTS voice data, if selected in the phone's system TTS engine, remains a system-level network operation.


## Qunswer 0.2.3 updates

- Incoming-call notifications now include Answer and Decline actions, and ongoing-call notifications include End call. Full-screen activity is requested only when Android reports that the app is allowed to use full-screen intents.
- The notification channel ID is versioned to `qunswer_calls_v3` so Android creates a fresh channel with the updated call category and importance. Users can still manually lower notification importance in system settings.
- The auto-answer delay is read from DataStore for each incoming call (3–60 seconds, default 10). The partial wake lock is time-limited and released on state change, user action or timeout.
- Manufacturer guidance is shown for common background restrictions. It is informational; the app cannot bypass OEM policy or silently enable autostart/battery settings.
- Debug builds use a stable public test key to avoid a different signature on each ephemeral GitHub runner. A one-time uninstall may be needed when moving from an APK signed by the previous ephemeral debug key. Production release signing remains separate.
- Arabic text preview builds the entire phrase in Egyptian Arabic and prefers a female-labelled `ar-EG` voice when the installed engine exposes one. Android does not provide a portable guarantee that every TTS engine supplies a female Egyptian voice.
- Call-history rows now offer direct call initiation (with runtime permission if needed) and a WhatsApp handoff via `wa.me`.

The cellular uplink restriction remains unchanged: there is no supported public Android API for injecting an app's TTS/audio into an ordinary SIM call. The required announcement + three-second post-playback hang-up must be implemented in a SIP/PBX/IVR call flow.


## Qunswer 0.2.4 implementation notes

- The default-dialer activity also declares the browsable `tel:` VIEW route alongside `ACTION_DIAL`.
- Contacts access is optional and is used only for the “unknown numbers only” auto-answer scope. If permission is denied or lookup fails, the app fails closed and does not auto-answer uncertain callers.
- Qunswer uses the official Telecom in-call UI callback and full-screen call notification rather than a persistent `SYSTEM_ALERT_WINDOW` overlay. This keeps the call screen scoped to actual calls and avoids requesting unrelated overlay access.
- Text/audio mode now has an inline switch and a headphone-only local audio preview control next to Finish. TTS engine/language installation and system TTS settings are linked from the voice section. These are local preview tools only.
- Android 14+ full-screen intent policy and manufacturer background management remain user/system controlled. The app cannot silently grant these special accesses or guarantee identical behavior on every OEM firmware.
- Custom DNS does not block core local Telecom, DataStore, Room, MediaPlayer or Android TTS functionality because these do not rely on advertising endpoints. Any future cloud IVR/PBX integration will require its provider endpoint to be reachable; DNS filtering can block external providers if the user blocks those domains.


## Qunswer 0.2.5 updates

- The active-call notification now includes the caller number when Telecom provides it.
- When a call is removed, Qunswer replaces the ongoing notification with a completed-call summary containing the number, duration and outcome (auto-answered, manually answered, declined or missed). Tapping the summary opens Qunswer and scrolls to call history.
- The service now handles Telecom `onBringToForeground(showDialpad)` and launches the Qunswer in-call activity from that system callback. The full-screen notification remains the lock-screen/idle fallback and is retried after notification-post failures. Android 14+ full-screen intent access remains a user/system decision.
- The app includes an in-app English/Arabic toggle, RTL layout direction, Arabic incoming-call labels, and translations for the main settings and voice workflow. Some OEM-provided system dialogs and system TTS settings remain in the device's language.
- Audio import/record preview is separated from the finish/mode control; local Save audio and Delete audio actions are provided. WhatsApp call-history action uses a dedicated WhatsApp-style icon.
- The package ID and debug signing identity are unchanged; version is 0.2.5 / versionCode 7.

### Still not possible in the local SIM path
The local audio player and Android TTS only play on the device. They cannot be routed into a cellular call uplink through a supported public Android API. No IVR/PBX service is embedded or provisioned in this package. A working IVR needs a selected SIP/PBX carrier, a reachable server/backend, credentials stored server-side, and a business number/call-forwarding route. A DNS filter can block that external provider if it blocks its domains; local Telecom, local files, local database and local TTS do not need ad/analytics domains.
