# Android companion (the phone in your bag)

This Android companion supports the existing Bluetooth workflow with the native iPhone app and the
QR-signaled, direct Wi-Fi pairing flow with the iPhone PWA. After the Wi-Fi link authenticates, the
same encrypted WebRTC channel can sync real contacts, SMS, call history, SIM and battery data, send
SMS replies, request Android calls, and receive files. Cellular call audio is not relayed over
Wi-Fi; calls requested from the PWA remain on the Android phone. The Bluetooth workflows remain
available for supported native-app features.

## What it needs

- Android 10 (API 29) or newer. Wi-Fi pairing needs both phones on the same reachable Wi-Fi network and Android internet access for HTTPS signaling. The iPhone's Personal Hotspot works because Android joins it as a client; when the Android phone hosts its own hotspot, the companion also advertises that hotspot interface to WebRTC as an extra host candidate, though the iPhone's hotspot remains the more reliable choice. The iPhone scans the Android QR once; Android does not need camera permission. Bluetooth LE is optional and used only for the legacy native-iPhone workflow.
- The Android home screen puts secure Wi-Fi pairing first and keeps the legacy Bluetooth connection controls available below it. Settings explains permissions, direct SMS grants, Bluetooth identity reset, locally received files, and in-app updates.
- In-app updates check the public GitHub release channel and, when a newer build is available, download it and hand it to Android's installer. The system installer still asks the user to confirm the install.
- Wi-Fi pairing uses the iPhone camera for one signed Android QR scan, then exchanges signed WebRTC offer/answer data automatically through a same-origin HTTPS signaling service. A short-lived Redis room holds signaling when configured; the WebRTC data channel is direct and end-to-end encrypted, with no STUN, TURN or payload relay. Bluetooth, contacts, call log, and phone-state permissions remain for their existing companion features. SMS read/receive/send permissions are requested for SMS sync and replies; phone-call control and microphone access are separate optional grants; notification permission is optional.
- The app supports English and Persian, follows the system light/dark setting, and mirrors its layout for Persian RTL.
- SMS sync and sending use Android's read, receive and send SMS permissions. The companion does not need to be your default SMS app.

## Pair with the iPhone PWA over Wi-Fi

1. Connect both phones to the same trusted Wi-Fi network. If you use a hotspot, let the iPhone share its Personal Hotspot and connect the Android phone to it; the Android phone's own hotspot is also advertised now, but the iPhone hotspot avoids the extra hop. Open the PWA on the iPhone.
2. On Android, tap the Wi-Fi pairing QR button. In the PWA, choose Pair / reconnect and scan that one-time QR.
3. On the iPhone, verify the Android name and key fingerprint, then approve. Android automatically receives the signed offer and publishes its signed answer through HTTPS; neither phone scans a second QR.
4. Keep the PWA open while the direct WebRTC connection authenticates. Both phones report connected only after the mutual authentication proof succeeds.

The HTTPS service carries only signed WebRTC signaling; its room expires and is deleted after use. Phone data and file bytes are not sent through the signaling service; they travel over the direct encrypted WebRTC channel. Reconnect requires a fresh one-time QR because PWA sessions are not resumed in iOS Safari, and incoming SMS appears only while the PWA is open and connected.

### Signaling service setup

For multi-instance deployments, configure Upstash Redis. Create one at <https://console.upstash.com/redis>, then enter its HTTPS REST URL and Standard REST token as `UPSTASH_REDIS_REST_URL` and `UPSTASH_REDIS_REST_TOKEN` in FreeMilk Project Details, and publish again. When both variables are absent, the server uses private in-memory rooms with the same short TTL, which is adequate for a small single-instance preview but not shared across server instances. The Android release currently defaults to the PhoneBridge published site (`https://second-phone-bridge-oanz.freemilk.app/api/v1`); the PWA only accepts a QR whose signaling address matches its own site, so if you pair on a different PWA deployment, build with `-PspbSignalingBaseUrl=https://your-host.example/api/v1` or set `SPB_SIGNALING_BASE_URL`.

## Build the APK

The Gradle wrapper and Kotlin sources are included. Release outputs are unsigned unless a private
keystore and its passwords are supplied through environment variables; no signing password is
stored in source. For a local signing key, set `SPB_KEYSTORE_PASSWORD` before running the script,
then use the same password for the build (or provide `SPB_KEY_PASSWORD` separately):

```bash
cd android
SPB_KEYSTORE_PASSWORD="$YOUR_SECRET" ./scripts/make-release-keystore.sh
SPB_KEYSTORE_PASSWORD="$YOUR_SECRET" ./gradlew :app:assembleRelease
```

For a signed GitHub Actions artifact, configure `SPB_KEYSTORE_BASE64`, `SPB_KEYSTORE_PASSWORD`,
`SPB_KEY_PASSWORD` and optionally `SPB_KEY_ALIAS` as repository secrets. The workflow never caches
a generated signing key. Without those secrets it still builds and uploads unsigned release outputs
and the debug APK. `./gradlew :app:assembleDebug` writes a debug APK that can be installed directly.

Pushing a change under `android/` makes GitHub Actions run tests and build APK/AAB outputs;
the artifacts can be downloaded from the run without a Mac.

## Call audio

Cellular call audio is relayed to the iPhone over a direct, encrypted channel between the two
phones. When the phones are paired the Android app also opens a short-lived, local-only TCP
server for audio and announces its address to the iPhone over the authenticated Bluetooth link
(`audio.channel`). Every packet on that channel is sealed with the same AES-GCM session key the
QR pairing agreed on, so an endpoint that cannot prove it holds the pairing key is dropped. No
signaling or relay server ever carries call audio. When the Wi-Fi channel is not connected, the
audio stays on the encrypted Bluetooth link, and the iPhone shows which path is actually live.

What each phone allows differs, so the app measures each direction instead of claiming it works:

| Direction | Capability | What happens |
| --- | --- | --- |
| Android → iPhone | `downlinkOnly` | The caller is heard on the iPhone. This is what a normally installed app gets on phones whose call downlink is readable; a privileged (optional, rooted) install lifts ROM restrictions. |
| Android → iPhone | `unsupported` | The phone does not expose cellular call audio to apps. The call stays on the Android phone and the iPhone says so. |
| iPhone → Android | `uplinkCapability: confirmed` | The tone test during a real call succeeded: the other side heard it, so the iPhone microphone may enter the call. Works on an ordinary, unrooted install. |
| iPhone → Android | `uplinkCapability: unverified / rejected` | The test has not run, or the other side heard nothing. The microphone never enters the call and the iPhone shows the fallback: talk on the Android phone. |

`CAPTURE_AUDIO_OUTPUT` and a locally playing AudioTrack are never treated as proof that the
uplink reaches the cellular call; only the confirmed tone test is. The probe opens the downlink
source, reads one buffer and closes it. Results are reported to the iPhone as `call.audio_status`
with `audioCapability` (downlink) and `uplinkCapability` (microphone) and shown in the iPhone's
Settings under Call audio, together with the reason when audio cannot be relayed.

Audio frames are 8 kHz mono G.711 µ-law, 20 ms each, four frames per packet, numbered with a
monotonic sequence and sent as `call.audio` over the direct Wi-Fi channel (or Bluetooth while the
channel is not up). They are played by `CallAudioEngine` on the iPhone behind a bounded jitter
buffer, and the iPhone drops stale or duplicate batches by sequence number so a reconnect cannot
replay old speech. Microphone frames travel back on the same channel as `call.audio.uplink`.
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
| `call.audio` / `call.audio.uplink` | both | Relayed call audio (direct Wi-Fi channel, sealed with the pairing key) |
| `audio.channel` | Android → iPhone | The announced local audio endpoint over the paired Bluetooth link |
| `call.audio_status` | Android → iPhone | Capability and diagnostic text |
| `call.audio_feedback` | iPhone → Android | One-tap audio-quality report |
| `error` | both | Human-readable failure |