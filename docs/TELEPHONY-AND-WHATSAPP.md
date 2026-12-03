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


## Qunswer 0.2.1 default dialer implementation

The Android app now declares an `InCallService`, an `ACTION_DIAL` activity and a full-screen call activity. On Android 10+, the user can explicitly grant the `ROLE_DIALER` role from the app. When Telecom binds the service, Qunswer displays incoming/ongoing call UI with answer, reject, mute and elapsed-time controls, and records completed calls in the local Room database.

When the Automation switch is ON, the service starts a 10-second window on an incoming ringing call. The Answer and Decline controls cancel that pending auto-answer; if the call is still ringing after the full 10 seconds, Qunswer calls Android Telecom `answer(0)`. With Automation OFF, no automatic answer is scheduled. This behavior is implemented in the app source but must be verified on physical devices and carrier/OEM combinations before production use.

The app posts a high-importance call notification with a full-screen intent. On Android 14+, users may need to grant full-screen notification access in system settings; notification permission must also be enabled on Android 13+. If those permissions are denied, Android may show only a limited alert or suppress the notification UI.

The written-message preview is sequenced as three TTS segments: `Welcome I'm {name} from {company} Company`, the saved user message, then `Bye bye.` The message segment uses Arabic TTS when Arabic script is detected; the fixed greeting and sign-off use English TTS. If an imported or recorded audio file is selected, preview plays that file alone and does not prepend or append speech. Clearing the selected audio returns to text mode.

**Still requires provider setup:** Qunswer's Android `InCallService` manages SIM call controls, but Android does not expose a supported public API for injecting arbitrary app audio into a cellular call's uplink. The caller-audible automatic announcement, automatic hang-up after playback and provider callbacks must be implemented in the chosen SIP/PBX service. No SIP provider has been selected or credentials configured in this project yet. Do not describe the local preview as caller-audible.

Real-device verification is still required for default-dialer role eligibility, lock-screen full-screen presentation, dual-SIM behavior, call waiting, Bluetooth/audio routes, manufacturer background restrictions and call history on the user's target phone.
