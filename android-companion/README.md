# Android companion (the phone in your bag)

This Android companion supports the existing Bluetooth workflow with the native iPhone app and the
new QR-signaled, direct Wi-Fi pairing flow with the iPhone PWA. The current Wi-Fi milestone establishes
an authenticated encrypted link only; it does not yet sync contacts, SMS, calls or files over Wi-Fi.
The existing Bluetooth workflows remain available for supported native-app features.

## What it needs

- Android 10 (API 29) or newer. Wi-Fi pairing needs both phones on the same reachable Wi-Fi network and Android internet access for HTTPS signaling. The iPhone scans the Android QR once; Android does not need camera permission. Bluetooth LE is optional and used only for the legacy native-iPhone workflow.
- The Android home screen puts secure Wi-Fi pairing first and keeps the legacy Bluetooth connection controls available below it. Settings explains permissions, SMS default-app setup, Bluetooth identity reset, and locally received files.
- Wi-Fi pairing uses the iPhone camera for one signed Android QR scan, then exchanges signed WebRTC offer/answer data automatically through a same-origin HTTPS signaling service. A short-lived Redis room holds signaling only; the WebRTC data channel is direct and end-to-end encrypted, with no STUN, TURN or payload relay. Bluetooth, contacts, call log, and phone-state permissions remain for their existing companion features. Phone-call control and microphone access are separate optional grants; notification permission is optional.
- The app supports English and Persian, follows the system light/dark setting, and mirrors its layout for Persian RTL.
- To sync and send SMS it must be the default SMS app, which Settings offers to set up.

## Pair with the iPhone PWA over Wi-Fi

1. Connect both phones to the same trusted Wi-Fi network and open the PWA on the iPhone.
2. On Android, tap the Wi-Fi pairing QR button. In the PWA, choose Pair / reconnect and scan that one-time QR.
3. On the iPhone, verify the Android name and key fingerprint, then approve. Android automatically receives the signed offer and publishes its signed answer through HTTPS; neither phone scans a second QR.
4. Keep the PWA open while the direct WebRTC connection authenticates. Both phones report connected only after the mutual authentication proof succeeds.

The HTTPS service carries only signed WebRTC signaling; Redis removes the short-lived room automatically. Phone data and future content transfers are not sent through the signaling service. This pairing milestone establishes the link only; PWA data sync is not enabled, and the Bluetooth workflows are unchanged.

### Signaling service setup

The server must have an Upstash Redis database configured before pairing. Create one at <https://console.upstash.com/redis>, then enter its HTTPS REST URL and Standard REST token as `UPSTASH_REDIS_REST_URL` and `UPSTASH_REDIS_REST_TOKEN` in FreeMilk Project Details, and publish again. The Android release currently defaults to the PhoneBridge preview URL; for another PWA deployment, build with `-PspbSignalingBaseUrl=https://your-host.example/api/v1` or set `SPB_SIGNALING_BASE_URL`.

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