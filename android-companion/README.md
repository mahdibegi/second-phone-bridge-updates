# Android companion (the phone in your bag)

The iPhone app is the front end. This Android app is the other half of the bridge: it keeps the
connection to the iPhone, reads the phone's contacts, SMS and call history, places calls and sends
messages through the phone's own SIMs, and relays the cellular call audio.

## What it needs

- Android 10 (API 29) or newer, with Bluetooth LE.
- The Android home screen shows pairing/connection state, Calls and SMS readiness, and an actionable call-audio capability check. Settings explains permissions, SMS default-app setup, pairing-code reset, and locally received files.
- Required permissions are explained before the system prompt: nearby devices (Bluetooth on Android 12+), contacts, call log, and phone state. Phone-call control and microphone access are separate optional grants; notification permission is optional.
- The app supports English and Persian, follows the system light/dark setting, and mirrors its layout for Persian RTL.
- To sync and send SMS it must be the default SMS app, which Settings offers to set up.

## Build the APK

The Gradle wrapper, the Kotlin sources and a signing script are all here, so the APK is built
without Android Studio:

```bash
cd android-companion
./scripts/make-release-keystore.sh   # once: creates keystore/second-phone-bridge.jks, never committed
./gradlew :app:assembleRelease       # writes app/build/outputs/apk/release/app-release.apk
```

`./gradlew :app:assembleDebug` writes a debug APK instead. Either APK installs with
`adb install` or by opening the file on the phone.

Pushing a change under `android-companion/` makes GitHub Actions build both APKs and attach them to
the run, so the file can be downloaded from GitHub without a Mac.

## Call audio

Cellular call audio is relayed to the iPhone over the same encrypted Bluetooth link the rest of the
bridge uses. What each phone allows differs, so the app measures it instead of claiming it works:

| Capability | What happens |
| --- | --- |
| `twoWay` | The caller is heard on the iPhone and the iPhone microphone is played into the call. Requires a build holding `CAPTURE_AUDIO_OUTPUT`, which Android grants only to system-signed apps. |
| `downlinkOnly` | The caller is heard on the iPhone; talking continues on the Android phone. This is what a normally installed app gets on phones whose call downlink is readable. |
| `unsupported` | The phone does not share cellular call audio with apps. The call stays on the Android phone and the iPhone says so. |

The probe opens the downlink source, reads one buffer and closes it. The result is reported to the
iPhone as `call.audio_status` and shown in the iPhone's Settings under Call audio, together with the
reason when audio cannot be relayed.

Audio frames are 8 kHz mono G.711 µ-law, 20 ms each, four frames per packet, sent as `call.audio`
and played by `CallAudioEngine` on the iPhone. Microphone frames travel back as `call.audio.uplink`.
Realtime frames are never queued behind a backlog: when the link is congested, stale frames are
dropped rather than played late.

## Protocol

Both sides speak JSON packets, either in the clear (`hello`, `hello.ack`) or sealed with AES-GCM
under a key derived with P-256 ECDH and HKDF-SHA256 from the QR-code pairing. Packets are framed with a
4-byte big-endian length and carried over two GATT characteristics.

| Packet | Direction | Purpose |
| --- | --- | --- |
| `hello` / `hello.ack` | both | Pairing handshake, exchanges public keys |
| `secure.ready` | Android → iPhone | Session key established |
| `sync.request` / `sync.result` | iPhone → Android → iPhone | Contacts, conversations, calls, SIMs |
| `sms.send` / `sms.sent` / `sms.received` | both | SMS sending and delivery |
| `call.request` / `call.started` | iPhone → Android | Place a call on a chosen SIM |
| `call.incoming` / `call.state` | Android → iPhone | Ringing, active, idle |
| `call.answer` / `call.end` | iPhone → Android | Answer or hang up on the Android phone |
| `call.audio` / `call.audio.uplink` | both | Relayed call audio |
| `call.audio_status` | Android → iPhone | Capability and diagnostic text |
| `call.audio_feedback` | iPhone → Android | One-tap audio-quality report |
| `error` | both | Human-readable failure |